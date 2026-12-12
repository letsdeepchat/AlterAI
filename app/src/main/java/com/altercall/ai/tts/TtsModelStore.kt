package com.altercall.ai.tts

import android.content.Context
import android.net.Uri
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * Locates, verifies and (for side-loading) imports the offline neural voice models.
 *
 * Sources, in priority order (models are NEVER downloaded at runtime; the app has no INTERNET):
 *  1. SIDELOADED: filesDir/tts/<family>/        (imported from a .zip via the Storage Access Framework)
 *  2. PUSHED:     externalFilesDir/tts/<family>/ (adb push, for development)
 *  3. PLAY_PACK:  <pack>/assets/tts/<family>/  (Play fast-follow asset pack "tts_assets", 1.2.0: downloaded by the
 *                                                Play Store right after install, see [VoicePack])
 *  4. ASSETS:     assets/tts/<family>/          (bundled into a sideload APK with -PbundleTtsModels=true, or an
 *                                                install-time pack from 1.0.x–1.1.x)
 *
 * Each model directory carries manifest.json (written by tools/fetch_tts_models.sh) listing every
 * file with its size and SHA-256. Integrity is verified with a full SHA-256 pass once per
 * install/update/import and cached by fingerprint; afterwards only cheap existence checks run.
 */
class TtsModelStore(private val context: Context, private val pack: VoicePack? = null) {

    enum class Source { SIDELOADED, PUSHED, PLAY_PACK, ASSETS }

    data class Manifest(
        val family: TtsTier,
        val name: String,
        val model: String,
        val tokens: String,
        val voices: String?,
        val dataDir: String,
        val dictDir: String?,
        val lexicon: List<String>,
        val ruleFsts: List<String>,
        val speakers: Map<String, Int>,
        val files: List<FileEntry>,
        /** Piper only: voice-style speaker ("af_heart", …, "default") → Piper speaker standing in for it. */
        val voiceMap: Map<String, PiperVoice> = emptyMap(),
        /** Piper only: VITS sampling noise from the model card (null = sherpa defaults). */
        val noiseScale: Float? = null,
        val noiseScaleW: Float? = null,
    ) {
        data class FileEntry(val path: String, val size: Long, val sha256: String)
        val totalBytes get() = files.sumOf { it.size }
    }

    data class Located(val source: Source, val root: String, val manifest: Manifest)

    sealed interface Integrity {
        data object Ok : Integrity
        data class Corrupt(val file: String, val reason: String) : Integrity
    }

    private val prefs = context.getSharedPreferences("tts_model_store", Context.MODE_PRIVATE)

    fun locate(family: TtsTier): Located? {
        val dir = family.name.lowercase()
        listOf(
            Source.SIDELOADED to File(context.filesDir, "tts/$dir"),
            Source.PUSHED to context.getExternalFilesDir(null)?.let { File(it, "tts/$dir") },
            Source.PLAY_PACK to pack?.assetsDir()?.let { File(it, "tts/$dir") },
        ).forEach { (src, d) ->
            val m = d?.let { File(it, MANIFEST) }?.takeIf { it.isFile } ?: return@forEach
            parse(m.readText())?.let { return Located(src, d.absolutePath, it) }
        }
        return runCatching {
            context.assets.open("tts/$dir/$MANIFEST").use { parse(it.bufferedReader().readText()) }
        }.getOrNull()?.let { Located(Source.ASSETS, "tts/$dir", it) }
    }

    /** Full SHA-256 verification, cached by fingerprint so it runs once per install/import. */
    fun verify(loc: Located, force: Boolean = false): Integrity {
        val fp = fingerprint(loc)
        val key = "verified_${loc.manifest.family}_${loc.source}"
        if (!force && prefs.getString(key, null) == fp) return quickCheck(loc)
        for (f in loc.manifest.files) {
            val digest = runCatching { open(loc, f.path).use { sha256(it) } }.getOrElse {
                return Integrity.Corrupt(f.path, "missing (${it.javaClass.simpleName})")
            }
            if (digest.second != f.size) return Integrity.Corrupt(f.path, "size ${digest.second} ≠ ${f.size}")
            if (!digest.first.equals(f.sha256, ignoreCase = true)) return Integrity.Corrupt(f.path, "SHA-256 mismatch")
        }
        prefs.edit().putString(key, fp).apply()
        return Integrity.Ok
    }

    private fun quickCheck(loc: Located): Integrity {
        if (loc.source == Source.ASSETS) return Integrity.Ok // immutable until the next app update (= new fingerprint)
        loc.manifest.files.forEach { f ->
            val file = File(loc.root, f.path)
            if (!file.isFile || file.length() != f.size) return Integrity.Corrupt(f.path, "changed since verification")
        }
        return Integrity.Ok
    }

    /**
     * Turns a located model into loadable paths. espeak-ng data (and the jieba dict) must be real
     * directories, so for ASSETS they are copied once to noBackupFilesDir; the large model/voices
     * files stay in the APK and are read through AssetManager (no double storage).
     */
    fun resolve(loc: Located): ModelSpec {
        val m = loc.manifest
        val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
        return if (loc.source == Source.ASSETS) {
            val cache = File(context.noBackupFilesDir, "tts-cache/${m.family.name.lowercase()}")
            val stamp = File(cache, ".stamp")
            val fp = fingerprint(loc)
            if (!stamp.isFile || stamp.readText() != fp) {
                cache.deleteRecursively(); cache.mkdirs()
                (listOf(m.dataDir) + listOfNotNull(m.dictDir)).forEach { copyAssetDir(loc, it, cache) }
                stamp.writeText(fp)
            }
            fun a(p: String) = "${loc.root}/$p"
            ModelSpec(
                m.family, m.name, context.assets, a(m.model), a(m.tokens), m.voices?.let(::a),
                File(cache, m.dataDir).absolutePath, m.dictDir?.let { File(cache, it).absolutePath },
                m.lexicon.takeIf { it.isNotEmpty() }?.joinToString(",") { a(it) },
                m.ruleFsts.takeIf { it.isNotEmpty() }?.joinToString(",") { a(it) }, threads,
                m.noiseScale, m.noiseScaleW,
            )
        } else {
            fun f(p: String) = File(loc.root, p).absolutePath
            ModelSpec(
                m.family, m.name, null, f(m.model), f(m.tokens), m.voices?.let(::f), f(m.dataDir), m.dictDir?.let(::f),
                m.lexicon.takeIf { it.isNotEmpty() }?.joinToString(",") { f(it) },
                m.ruleFsts.takeIf { it.isNotEmpty() }?.joinToString(",") { f(it) }, threads,
                m.noiseScale, m.noiseScaleW,
            )
        }
    }

    /**
     * Imports a model .zip chosen by the user (SAF; no storage permission, no network).
     * Zip-slip safe, size-capped, verified against its manifest before it replaces anything.
     */
    fun importZip(uri: Uri): Result<Located> = runCatching {
        val staging = File(context.cacheDir, "tts-import-${System.nanoTime()}").apply { mkdirs() }
        try {
            var total = 0L
            context.contentResolver.openInputStream(uri)!!.use { raw ->
                ZipInputStream(raw.buffered()).use { zip ->
                    while (true) {
                        val e = zip.nextEntry ?: break
                        val out = File(staging, e.name).canonicalFile
                        require(out.path.startsWith(staging.canonicalPath + File.separator)) { "Unsafe path in zip: ${e.name}" }
                        if (e.isDirectory) { out.mkdirs(); continue }
                        out.parentFile?.mkdirs()
                        out.outputStream().use { o ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = zip.read(buf); if (n < 0) break
                                total += n
                                require(total <= MAX_IMPORT_BYTES) { "Model archive exceeds ${MAX_IMPORT_BYTES / 1_000_000} MB" }
                                o.write(buf, 0, n)
                            }
                        }
                    }
                }
            }
            val manifestFile = staging.walkTopDown().maxDepth(2).firstOrNull { it.name == MANIFEST }
                ?: error("No $MANIFEST in archive (build it with tools/fetch_tts_models.sh)")
            val manifest = parse(manifestFile.readText()) ?: error("Unreadable $MANIFEST")
            val root = manifestFile.parentFile!!
            val loc = Located(Source.SIDELOADED, root.absolutePath, manifest)
            val integrity = verify(loc, force = true)
            check(integrity is Integrity.Ok) { "Integrity check failed: $integrity" }
            val dest = File(context.filesDir, "tts/${manifest.family.name.lowercase()}")
            dest.deleteRecursively(); dest.parentFile?.mkdirs()
            check(root.renameTo(dest)) { "Could not move model into place" }
            val placed = Located(Source.SIDELOADED, dest.absolutePath, manifest)
            prefs.edit().putString("verified_${manifest.family}_${Source.SIDELOADED}", fingerprint(placed)).apply()
            placed
        } finally {
            staging.deleteRecursively()
        }
    }

    fun removeSideloaded(family: TtsTier) = File(context.filesDir, "tts/${family.name.lowercase()}").deleteRecursively()

    // ───────────────────────── internals ─────────────────────────

    private fun open(loc: Located, path: String): InputStream =
        if (loc.source == Source.ASSETS) context.assets.open("${loc.root}/$path") else File(loc.root, path).inputStream()

    private fun copyAssetDir(loc: Located, dir: String, dest: File) {
        loc.manifest.files.filter { it.path.startsWith("$dir/") }.forEach { f ->
            val out = File(dest, f.path); out.parentFile?.mkdirs()
            context.assets.open("${loc.root}/${f.path}").use { i -> out.outputStream().use { i.copyTo(it, 64 * 1024) } }
        }
    }

    private fun fingerprint(loc: Located): String = when (loc.source) {
        Source.ASSETS -> {
            val pi = context.packageManager.getPackageInfo(context.packageName, 0)
            "${loc.manifest.name}|${pi.lastUpdateTime}|${pi.longVersionCode}"
        }
        else -> loc.manifest.files.joinToString("|") { f -> File(loc.root, f.path).let { "${f.path}:${it.length()}:${it.lastModified()}" } }
            .let { sha256(it.byteInputStream()).first }
    }

    private fun sha256(input: InputStream): Pair<String, Long> {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(256 * 1024)
        var total = 0L
        while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n); total += n }
        return md.digest().joinToString("") { "%02x".format(it) } to total
    }

    private fun parse(json: String): Manifest? = runCatching {
        val o = JSONObject(json)
        require(o.optInt("format", 1) == 1)
        val family = when (o.getString("family")) { "kokoro" -> TtsTier.KOKORO; "piper" -> TtsTier.PIPER; else -> error("family") }
        fun list(k: String) = o.optJSONArray(k)?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty()
        val sp = o.optJSONObject("speakers")
        val files = o.getJSONArray("files")
        val vm = o.optJSONObject("voice_map")
        val vits = o.optJSONObject("vits")
        Manifest(
            family = family, name = o.getString("name"), model = o.getString("model"), tokens = o.getString("tokens"),
            voices = o.optString("voices").ifBlank { null }, dataDir = o.getString("data_dir"),
            dictDir = o.optString("dict_dir").ifBlank { null }, lexicon = list("lexicon"), ruleFsts = list("rule_fsts"),
            speakers = sp?.keys()?.asSequence()?.associateWith { sp.getInt(it) }.orEmpty(),
            files = List(files.length()) { i -> files.getJSONObject(i).let { Manifest.FileEntry(it.getString("path"), it.getLong("size"), it.getString("sha256")) } },
            voiceMap = vm?.keys()?.asSequence()?.associateWith { k ->
                vm.getJSONObject(k).let { PiperVoice(it.getInt("sid"), it.optDouble("speed", 1.0).toFloat(), it.optString("label")) }
            }.orEmpty(),
            noiseScale = vits?.optDouble("noise_scale")?.takeIf { !it.isNaN() }?.toFloat(),
            noiseScaleW = vits?.optDouble("noise_scale_w")?.takeIf { !it.isNaN() }?.toFloat(),
        )
    }.onFailure { Log.w(TAG, "Bad TTS manifest", it) }.getOrNull()

    companion object {
        private const val TAG = "TtsModelStore"
        const val MANIFEST = "manifest.json"
        const val MAX_IMPORT_BYTES = 600L * 1024 * 1024
    }
}
