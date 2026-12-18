package com.altercall.ai.tts

import android.content.Context
import android.util.Log
import com.altercall.BuildConfig
import com.altercall.R
import com.altercall.diagnostics.NativeGuard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executors

/**
 * On-device neural TTS (sherpa-onnx): Kokoro-82M primary, Piper VITS fallback.
 *
 *  - Loaded on demand only (1.2.0). Nothing loads it at app start or when Telecom binds the call
 *    service any more: a call loads it in the screening pipeline's last step ([loadForCall], while
 *    the caller still hears ringing) and frees it when the AI is done ([releaseAfterCall]).
 *    Rules › Preview and the simulator load it too, and it unloads itself after [IDLE_RELEASE_MS]
 *    without use. A saved contact's call, or any call that rings directly, never touches it.
 *  - [inspect] checks the models for Shield › Offline readiness without loading them.
 *  - prewarm(): verify model integrity → pick tier → load → benchmark RTF (cached per app
 *    version; skipped when loading for a call so the caller doesn't wait for it).
 *  - speak(): sentence-chunked streaming. Chunk n+1 is synthesised on the dedicated sherpa
 *    thread while chunk n plays on the AudioTrack, so first-audio latency ≈ synth(chunk 0).
 *  - Exactly one backend is resident at a time (Kokoro int8 ≈ 150–250 MB RSS).
 *  - Nothing here touches the network; model files come from TtsModelStore only.
 */
class NeuralTtsEngine(
    private val context: Context,
    private val store: TtsModelStore,
    private val scope: CoroutineScope,
    private val policy: TtsTierPolicy = TtsTierPolicy(),
) {
    data class ModelHealth(
        val installed: Boolean = false,
        val intact: Boolean = false,
        val rtf: Double? = null,
        val source: TtsModelStore.Source? = null,
        val name: String? = null,
        val sizeBytes: Long = 0,
        val detail: String = "Not checked",
    )

    data class Status(
        val tier: TtsTier = TtsTier.SYSTEM,
        val ready: Boolean = false,
        val loading: Boolean = false,
        val kokoro: ModelHealth = ModelHealth(),
        val piper: ModelHealth = ModelHealth(),
        val sherpaAvailable: Boolean = SherpaBackendFactory.AVAILABLE,
        val error: String? = null,
        /** True once a load attempt has finished (successfully or not). */
        val checked: Boolean = false,
        /** Verified and ready to load, but not in memory: it loads only when a call (or a preview) needs it. */
        val standby: Boolean = false,
        /**
         * 1.4.0: set when a screened call had to speak with the Android system voice (the neural voice wasn't ready or
         * failed), cleared when a call speaks with the neural voice again. Rules › Voice style shows it, so the fallback
         * a caller hears is never a silent one for the user.
         */
        val callFallbackAt: Long? = null,
    ) {
        val label: String get() = when (tier) {
            TtsTier.KOKORO -> "Kokoro-82M"
            TtsTier.PIPER -> "Piper VITS"
            TtsTier.SYSTEM -> "System voice"
        }
    }

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status

    /** Result of [prepareVoice]: the exact speaker a style will play as, or why it can't play (never a silent default). */
    sealed interface VoiceReady {
        data class Ready(val voice: ResolvedVoice, val model: String) : VoiceReady
        data class Failed(val reason: String) : VoiceReady
    }

    /** Synthesised preview lines, keyed by everything that changes the sound (see [VoiceCacheKey]). Memory only. */
    private val clips = ClipCache(MAX_CACHED_SAMPLES)

    /** sherpa OfflineTts is not thread-safe: every native call goes through this single thread. */
    private val sherpaThread = Executors.newSingleThreadExecutor { r -> Thread(r, "sherpa-tts").apply { priority = Thread.NORM_PRIORITY + 1 } }
        .asCoroutineDispatcher()
    private val loadMutex = Mutex()
    @Volatile private var backend: SherpaBackend? = null
    @Volatile private var loaded: TtsModelStore.Located? = null
    private var preferred: TtsTier = TtsTier.KOKORO
    @Volatile private var player: PcmStreamPlayer? = null
    private var prewarmJob: Job? = null
    private var unloadJob: Job? = null
    private var idleJob: Job? = null
    /** Off while a call loads the voice: the caller shouldn't wait for a benchmark. */
    @Volatile private var benchmarkOnLoad = true
    /** Screened calls using the voice right now; while > 0 the idle timer never unloads it. */
    private val callHolds = java.util.concurrent.atomic.AtomicInteger(0)
    /** A screened call is using the voice right now. */
    val inCall: Boolean get() = callHolds.get() > 0
    private val prefs = context.getSharedPreferences("neural_tts", Context.MODE_PRIVATE)

    /** Low-RAM devices (or < 3 GB) get Piper whenever it is installed: ~50 MB resident vs ~200 MB for Kokoro. */
    val lowMemory: Boolean by lazy {
        val am = context.getSystemService(android.app.ActivityManager::class.java)
        val mi = android.app.ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
        am?.isLowRamDevice == true || (mi.totalMem in 1 until 3L * 1024 * 1024 * 1024)
    }

    /** Idempotent; safe to call from the call pipeline, Rules and the simulator. */
    @Synchronized
    fun prewarm(preferredTier: TtsTier = preferred, benchmark: Boolean = true): Job {
        val changed = preferredTier != preferred
        idleJob?.cancel()
        if (!changed) prewarmJob?.let { return it }   // one attempt per cycle; reload()/release() start a new one
        preferred = preferredTier
        benchmarkOnLoad = benchmark
        prewarmJob?.cancel()
        _status.update { it.copy(checked = false) }
        val pendingUnload = unloadJob
        return scope.launch {
            pendingUnload?.join()   // a release() issued just before must not unload what we load now
            if (changed) loadMutex.withLock { unload() }
            ensureLoaded()
        }.also { prewarmJob = it }
    }

    /** Waits for the current load attempt; true only if a neural voice is ready. */
    suspend fun awaitReady(timeoutMs: Long): Boolean {
        prewarm()
        return withTimeoutOrNull(timeoutMs) { status.first { it.checked && !it.loading } }?.ready == true
    }

    /**
     * Rules › Preview (1.4.0). Loads the engine for [voice] and waits as long as loading really takes (up to [timeoutMs],
     * with a spinner on screen), then says exactly which speaker the style plays as. Before 1.4.0 Preview went through
     * [HybridVoiceOutput] with a 2.5 s wait: the engine has been loaded on demand since 1.2.0 and unloads after a minute
     * idle, so a cold load (plus the first-run speed benchmark) nearly always took longer, and Preview silently spoke
     * with the Android system voice. That is why Heart, Bella and every other chip sounded identical.
     */
    suspend fun prepareVoice(voice: VoiceStyle, speed: Float, timeoutMs: Long): VoiceReady {
        if (inCall) return VoiceReady.Failed(context.getString(R.string.voice_err_in_call))
        if (!SherpaBackendFactory.AVAILABLE) return VoiceReady.Failed(context.getString(R.string.voice_err_no_engine))
        prewarm(voice.family)
        val st = withTimeoutOrNull(timeoutMs) { status.first { it.checked && !it.loading } }
            ?: return VoiceReady.Failed(context.getString(R.string.voice_err_timeout, (timeoutMs / 1000).toInt()))
        if (!st.ready || backend == null) return VoiceReady.Failed(failureReason(st))
        val r = describe(voice, speed) ?: return VoiceReady.Failed(failureReason(_status.value))
        val model = loaded?.manifest?.name.orEmpty()
        return VoiceReady.Ready(r, model)
    }

    /** Why no neural voice is available, in words for the user. */
    fun failureReason(s: Status = _status.value): String = when {
        !s.sherpaAvailable -> context.getString(R.string.voice_err_no_engine)
        !s.kokoro.installed && !s.piper.installed -> context.getString(R.string.voice_err_not_installed)
        s.kokoro.installed && !s.kokoro.intact && !(s.piper.installed && s.piper.intact) ->
            context.getString(R.string.voice_err_model_check, s.kokoro.detail)
        s.piper.installed && !s.piper.intact && !s.kokoro.installed -> context.getString(R.string.voice_err_model_check, s.piper.detail)
        s.error != null -> context.getString(R.string.voice_err_engine, s.error)
        else -> context.getString(R.string.voice_err_generic)
    }

    /** A screened call spoke with the system voice ([usedSystem]) or with the neural voice again. */
    fun noteCallVoice(usedSystem: Boolean) = _status.update { it.copy(callFallbackAt = if (usedSystem) System.currentTimeMillis() else null) }

    /**
     * Screening pipeline, step 5: load the voice for a call the AI is about to answer, waiting at most [timeoutMs]
     * (the caller hears ringing meanwhile). False: not ready in time, and the AI starts with the system voice.
     * Each call balances this with [releaseAfterCall].
     */
    suspend fun loadForCall(tier: TtsTier, timeoutMs: Long): Boolean {
        callHolds.incrementAndGet()
        if (tier == TtsTier.SYSTEM) return false
        prewarm(tier, benchmark = false)
        return withTimeoutOrNull(timeoutMs) { status.first { it.checked && !it.loading } }?.ready == true
    }

    /** The AI is done with a call: unload the voice now, unless another screened call still uses it. */
    fun releaseAfterCall() {
        if (callHolds.updateAndGet { (it - 1).coerceAtLeast(0) } == 0) release()
    }

    /**
     * For Shield › Offline readiness: verify the installed models and pick the tier a call would use, without
     * loading anything into memory. Integrity is cached per app version, so this is cheap after the first run.
     */
    fun inspect(): Job = scope.launch {
        if (backend != null || _status.value.loading) return@launch // loaded or loading: the live status already says it all
        loadMutex.withLock {
            if (backend != null) return@withLock
            if (!SherpaBackendFactory.AVAILABLE) {
                _status.update { it.copy(tier = TtsTier.SYSTEM, ready = false, checked = true, standby = false, error = "sherpa-onnx not bundled in this build") }
                return@withLock
            }
            val k = tripped(TtsTier.KOKORO) ?: health(store.locate(TtsTier.KOKORO), TtsTier.KOKORO)
            val p = tripped(TtsTier.PIPER) ?: health(store.locate(TtsTier.PIPER), TtsTier.PIPER)
            val tier = policy.choose(k.toState(), p.toState(), preferred, lowMemory)
            _status.update { it.copy(kokoro = k, piper = p, tier = tier, ready = false, loading = false, checked = true, standby = tier != TtsTier.SYSTEM) }
        }
    }

    /** Unloads the voice after [IDLE_RELEASE_MS] without use, unless a call holds it. */
    private fun scheduleIdleRelease() {
        idleJob?.cancel()
        idleJob = scope.launch {
            kotlinx.coroutines.delay(IDLE_RELEASE_MS)
            if (callHolds.get() == 0 && player == null && backend != null) { Log.i(TAG, "idle: unloading the neural voice"); release() }
        }
    }

    val isReady get() = _status.value.ready && backend != null

    private suspend fun ensureLoaded() = loadMutex.withLock {
        if (backend != null) { _status.update { it.copy(checked = true, loading = false) }; return@withLock }
        _status.update { it.copy(loading = true, error = null) }
        try {
            if (!SherpaBackendFactory.AVAILABLE) {
                _status.update { it.copy(tier = TtsTier.SYSTEM, ready = false, loading = false, checked = true, error = "sherpa-onnx not bundled in this build") }
                return@withLock
            }
            val kLoc = store.locate(TtsTier.KOKORO)
            val pLoc = store.locate(TtsTier.PIPER)
            val kHealth = tripped(TtsTier.KOKORO) ?: health(kLoc, TtsTier.KOKORO)
            val pHealth = tripped(TtsTier.PIPER) ?: health(pLoc, TtsTier.PIPER)
            _status.update { it.copy(kokoro = kHealth, piper = pHealth) }

            var tier = policy.choose(kHealth.toState(), pHealth.toState(), preferred, lowMemory)
            while (tier != TtsTier.SYSTEM) {
                val loc = if (tier == TtsTier.KOKORO) kLoc!! else pLoc!!
                val ok = load(loc)
                if (ok) {
                    val rtf = if (benchmarkOnLoad) benchmarkIfNeeded(loc) else cachedRtf(loc)
                    updateHealth(tier) { it.copy(rtf = rtf) }
                    val s = _status.value
                    val next = policy.choose(s.kokoro.toState(), s.piper.toState(), preferred, lowMemory)
                    if (next == tier) break
                    Log.i(TAG, "$tier RTF ${"%.2f".format(rtf)} too slow → $next")
                    unload(); tier = next; continue
                }
                updateHealth(tier) { it.copy(intact = false, detail = "Failed to load") }
                val s = _status.value
                tier = policy.choose(s.kokoro.toState(), s.piper.toState(), preferred, lowMemory)
            }
            _status.update { it.copy(tier = tier, ready = tier != TtsTier.SYSTEM && backend != null, loading = false, checked = true, standby = false) }
            if (backend != null && callHolds.get() == 0) scheduleIdleRelease()
        } catch (t: Throwable) {
            Log.e(TAG, "neural TTS init failed", t)
            unload()
            _status.update { it.copy(tier = TtsTier.SYSTEM, ready = false, loading = false, checked = true, error = t.message) }
        }
    }

    /**
     * A tier whose native code crashed the app on this version is not loaded again (NativeGuard):
     * the call assistant uses the other neural voice or the system voice instead of crash-looping.
     */
    private fun tripped(tier: TtsTier): ModelHealth? {
        val trip = NativeGuard.trip(NativeGuard.Steps.tts(tier.name)) ?: return null
        Log.w(TAG, "$tier skipped: it crashed the app on this version (${trip.reason})")
        return ModelHealth(installed = true, intact = false, detail = "Turned off after it crashed on this phone (${trip.reason}). Using another voice.")
    }

    private fun health(loc: TtsModelStore.Located?, tier: TtsTier): ModelHealth {
        if (loc == null) return ModelHealth(detail = "Not installed")
        val integrity = runCatching { store.verify(loc) }.getOrElse { TtsModelStore.Integrity.Corrupt("?", it.message ?: "error") }
        val cachedRtf = prefs.getFloat(rtfKey(loc), -1f).takeIf { it > 0 }?.toDouble()
        return ModelHealth(
            installed = true, intact = integrity is TtsModelStore.Integrity.Ok, rtf = cachedRtf, source = loc.source,
            name = loc.manifest.name, sizeBytes = loc.manifest.totalBytes,
            detail = when (integrity) {
                TtsModelStore.Integrity.Ok -> "Verified (SHA-256)"
                is TtsModelStore.Integrity.Corrupt -> "Integrity failed: ${integrity.file} ${integrity.reason}"
            },
        ).also { if (integrity !is TtsModelStore.Integrity.Ok) Log.w(TAG, "$tier model corrupt: $integrity") }
    }

    private suspend fun load(loc: TtsModelStore.Located): Boolean = withContext(sherpaThread) {
        unloadLocked()
        runCatching {
            val spec = store.resolve(loc)
            backend = NativeGuard.guard(NativeGuard.Steps.tts(loc.manifest.family.name)) { SherpaBackendFactory.create(spec) }
            loaded = loc
            backend != null
        }.onFailure { Log.e(TAG, "load ${loc.manifest.name} failed", it) }.getOrDefault(false)
    }

    /** The RTF measured earlier on this app version, or null (unmeasured models are allowed; see [TtsTierPolicy]). */
    private fun cachedRtf(loc: TtsModelStore.Located): Double? = prefs.getFloat(rtfKey(loc), -1f).takeIf { it > 0 }?.toDouble()

    private suspend fun benchmarkIfNeeded(loc: TtsModelStore.Located): Double {
        val key = rtfKey(loc)
        prefs.getFloat(key, -1f).takeIf { it > 0 }?.let { return it.toDouble() }
        val b = backend ?: return Double.POSITIVE_INFINITY
        val rtf = withContext(sherpaThread) {
            NativeGuard.guard(NativeGuard.Steps.tts(loc.manifest.family.name)) {
                b.generate("Warming up.", 0, 1f, null) { true } // first run pays graph-init cost; exclude it
                val t0 = System.nanoTime()
                val n = b.generate(BENCHMARK_TEXT, 0, 1f, null) { true }
                TtsTierPolicy.rtf((System.nanoTime() - t0) / 1_000_000, n, b.sampleRate)
            }
        }
        prefs.edit().putFloat(key, rtf.toFloat()).apply()
        Log.i(TAG, "${loc.manifest.name} RTF=${"%.3f".format(rtf)}")
        return rtf
    }

    /**
     * Streams [text] in the given voice to an AudioTrack with [usage]. Returns true when the whole
     * line was played; false if the engine isn't ready or synthesis/playback failed (caller falls back).
     */
    suspend fun speak(text: String, voice: VoiceStyle, speed: Float, usage: Int, cache: Boolean = false): Boolean {
        if (!isReady) return false
        val b = backend ?: return false
        val loc = loaded ?: return false
        val r = route(voice, speed, loc, b.numSpeakers)
        val key = VoiceCacheKey.of(voice.id, r, text)
        val cached = if (cache) clips.get(key)?.takeIf { it.sampleRate == b.sampleRate } else null
        verify(voice, r, loc, usage, cache = when { !cache -> "bypass"; cached != null -> "hit"; else -> "miss" })
        if (cached != null) return playClip(cached, usage)
        val chunks = SentenceChunker.chunk(text).ifEmpty { return true }
        // Preview: keep what was synthesised, and cache it only if the whole line played.
        val recorded = if (cache) ArrayList<FloatArray>() else null
        // A device that refuses this output format must cost the line, never the process: this runs
        // on the caller's dispatcher (the main thread for Preview, the InCallService during a call).
        val out = try {
            PcmStreamPlayer(b.sampleRate, usage)
        } catch (e: RuntimeException) {
            Log.e(TAG, "audio output refused at ${b.sampleRate} Hz; falling back", e)
            return false
        }
        player = out
        return try {
            coroutineScope {
                // Unbounded: a sentence of float PCM is ~100–400 KB, and a blocking/bounded send would
                // either stall the sherpa thread or (with trySend) silently truncate audio.
                val pcm = Channel<FloatArray>(Channel.UNLIMITED)
                val producer = launch(sherpaThread) {
                    try {
                        NativeGuard.guard(NativeGuard.Steps.tts(loc.manifest.family.name), crumb = false) {
                            chunks.forEachIndexed { i, c ->
                                b.generate(c, r.sid, r.speed, r.lang) { samples ->
                                    recorded?.add(samples)
                                    pcm.trySend(samples)
                                    isActive // false after stop()/cancel → sherpa aborts generation
                                }
                                if (i < chunks.lastIndex) {
                                    val pause = FloatArray(b.sampleRate * INTER_SENTENCE_PAUSE_MS / 1000)
                                    recorded?.add(pause)
                                    pcm.send(pause)
                                }
                            }
                        }
                    } finally { pcm.close() }
                }
                withContext(kotlinx.coroutines.Dispatchers.IO) {
                    out.start()
                    for (samples in pcm) if (!out.write(samples)) { producer.cancel(); break }
                    out.drain()
                }
                (isActive && !out.wasStopped).also { complete ->
                    if (complete && recorded != null) clips.put(key, Clip(b.sampleRate, recorded))
                }
            }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            Log.e(TAG, "neural speak failed", t); false
        } finally {
            out.release()
            if (player === out) player = null
            if (callHolds.get() == 0) scheduleIdleRelease()
        }
    }

    /** Plays a cached preview clip; same stop() and idle-unload rules as a synthesised line. */
    private suspend fun playClip(clip: Clip, usage: Int): Boolean {
        val out = try { PcmStreamPlayer(clip.sampleRate, usage) } catch (e: RuntimeException) {
            Log.e(TAG, "audio output refused at ${clip.sampleRate} Hz", e); return false
        }
        player = out
        return try {
            withContext(kotlinx.coroutines.Dispatchers.IO) {
                out.start()
                for (samples in clip.samples) if (!out.write(samples)) break
                out.drain()
            }
            !out.wasStopped
        } finally {
            out.release()
            if (player === out) player = null
            if (callHolds.get() == 0) scheduleIdleRelease()
        }
    }

    /**
     * Debug builds only: one line per spoken line with the exact voice passed to sherpa, so a "every voice sounds the
     * same" report can be checked with `adb logcat -s NeuralTtsEngine`.
     */
    private fun verify(voice: VoiceStyle, r: ResolvedVoice, loc: TtsModelStore.Located, usage: Int, cache: String) {
        if (!BuildConfig.DEBUG) return
        Log.d(TAG, "speak voiceId=${voice.id} engine=${loc.manifest.family} model=${loc.manifest.name} source=${loc.source} " +
            "sid=${r.sid} exact=${r.exact} lang=${r.lang ?: "model-default"} speed=${"%.2f".format(r.speed)} cache=$cache usage=$usage")
    }

    fun stop() { player?.stop() }

    /**
     * What [voice] plays as right now: the Kokoro speaker and accent, or the Piper speaker the
     * manifest maps it to. Null while no neural model is loaded (the system voice speaks).
     */
    fun describe(voice: VoiceStyle, speed: Float = 1f): ResolvedVoice? {
        val loc = loaded ?: return null
        if (!isReady) return null
        return route(voice, speed, loc, backend?.numSpeakers ?: Int.MAX_VALUE)
    }

    /** Chips that would sound the same on the loaded model (empty for the shipped models); see [VoiceRouting.collisions]. */
    fun collisions(): List<List<String>> {
        val loc = loaded ?: return emptyList()
        return VoiceRouting.collisions(
            loc.manifest.family,
            if (loc.manifest.family == TtsTier.KOKORO) loc.manifest.speakers else emptyMap(),
            if (loc.manifest.family == TtsTier.PIPER) loc.manifest.voiceMap else emptyMap(),
            backend?.numSpeakers ?: Int.MAX_VALUE,
        )
    }

    private fun route(voice: VoiceStyle, speed: Float, loc: TtsModelStore.Located, numSpeakers: Int) = VoiceRouting.resolve(
        voice = voice, loaded = loc.manifest.family,
        kokoroSpeakers = if (loc.manifest.family == TtsTier.KOKORO) loc.manifest.speakers else emptyMap(),
        piperVoices = if (loc.manifest.family == TtsTier.PIPER) loc.manifest.voiceMap else emptyMap(),
        userSpeed = speed, numSpeakers = numSpeakers,
    )

    /** Frees the native model (≈150–250 MB). Next speak()/prewarm() reloads it. */
    @Synchronized
    fun release() {
        stop()
        idleJob?.cancel()
        prewarmJob?.cancel()
        prewarmJob = null
        // Still verified on disk: Shield shows it on standby rather than "loading".
        _status.update { it.copy(ready = false, loading = false, standby = it.tier != TtsTier.SYSTEM && it.checked) }
        unloadJob = scope.launch { loadMutex.withLock { unload() } }
    }

    /** Forces re-verification + reload, e.g. after importing a model. Also gives a crashed tier another try. */
    fun reload() {
        TtsTier.entries.forEach { NativeGuard.clearTrip(NativeGuard.Steps.tts(it.name)) }
        clips.clear() // a new model sounds different: cached clips of the old one must not play
        release(); prewarm()
    }

    private suspend fun unload() = withContext(sherpaThread) { unloadLocked() }
    private fun unloadLocked() { runCatching { backend?.release() }; backend = null; loaded = null }

    private fun updateHealth(t: TtsTier, f: (ModelHealth) -> ModelHealth) = _status.update {
        if (t == TtsTier.KOKORO) it.copy(kokoro = f(it.kokoro)) else it.copy(piper = f(it.piper))
    }

    private fun ModelHealth.toState() = TtsTierPolicy.ModelState(installed, intact, rtf)

    private fun rtfKey(loc: TtsModelStore.Located): String {
        val v = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
        return "rtf_${loc.manifest.name}_${loc.source}_$v"
    }

    private companion object {
        const val TAG = "NeuralTtsEngine"
        const val INTER_SENTENCE_PAUSE_MS = 140
        const val BENCHMARK_TEXT = "Hi, you've reached the call assistant. Please tell me your name and why you're calling."
        /** Preview and simulator: unload a minute after the last line spoken. */
        const val IDLE_RELEASE_MS = 60_000L
        /** About 45 s of 24 kHz audio (≈4 MB of floats) of preview clips at most. */
        const val MAX_CACHED_SAMPLES = 24_000 * 45
    }
}

/** One synthesised line: float PCM chunks at [sampleRate]. */
internal class Clip(val sampleRate: Int, val samples: List<FloatArray>) {
    val size: Int = samples.sumOf { it.size }
}

/** Least-recently-used clips, capped by total samples. Thread-safe. */
internal class ClipCache(private val maxSamples: Int) {
    private val map = LinkedHashMap<VoiceCacheKey, Clip>(8, 0.75f, true)
    private var total = 0

    @Synchronized fun get(key: VoiceCacheKey): Clip? = map[key]

    @Synchronized fun put(key: VoiceCacheKey, clip: Clip) {
        if (clip.size > maxSamples) return
        map.remove(key)?.let { total -= it.size }
        map[key] = clip
        total += clip.size
        val it = map.entries.iterator()
        while (total > maxSamples && it.hasNext()) { total -= it.next().value.size; it.remove() }
    }

    @Synchronized fun clear() { map.clear(); total = 0 }

    @get:Synchronized val count: Int get() = map.size
}
