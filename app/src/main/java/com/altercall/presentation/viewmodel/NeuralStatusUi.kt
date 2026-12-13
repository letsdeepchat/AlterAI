package com.altercall.presentation.viewmodel

import com.altercall.ai.tts.NeuralTtsEngine
import com.altercall.ai.tts.TtsModelStore
import com.altercall.ai.tts.TtsTier
import com.altercall.presentation.ui.model.Check

/** Neural engine status → (check, title, detail) for Shield › Offline readiness and Rules › Voice style. */
internal data class NeuralUi(val check: Check, val title: String, val detail: String)

/** [packNote]: where Google Play's voice download stands (1.2.0 fast-follow pack), when the voices aren't here yet. */
internal fun NeuralTtsEngine.Status.toUi(packNote: String? = null): NeuralUi {
    fun rtf(h: NeuralTtsEngine.ModelHealth) = h.rtf?.let { " · RTF %.2f".format(it) }.orEmpty()
    fun src(h: NeuralTtsEngine.ModelHealth) = when (h.source) {
        TtsModelStore.Source.ASSETS -> "bundled"
        TtsModelStore.Source.SIDELOADED -> "imported"
        TtsModelStore.Source.PUSHED -> "adb-pushed"
        TtsModelStore.Source.PLAY_PACK -> "from Google Play"
        null -> "—"
    }
    fun mb(h: NeuralTtsEngine.ModelHealth) = if (h.sizeBytes > 0) " · ${h.sizeBytes / 1_000_000} MB" else ""
    return when {
        !sherpaAvailable -> NeuralUi(Check.WARN, "System voice (fallback)", "Neural engine not bundled in this build — see README › Neural voice")
        !checked || loading -> NeuralUi(Check.PENDING, "Loading neural voice…", "Verifying SHA-256 integrity and warming up")
        // 1.2.0: verified on disk but not in memory. It loads only when the AI answers a call and is freed after.
        standby && !ready && tier == TtsTier.KOKORO -> NeuralUi(Check.OK, "Kokoro-82M · on standby",
            "SHA-256 verified · ${src(kokoro)}${mb(kokoro)}${rtf(kokoro)} · loads only when the AI answers a call")
        standby && !ready && tier == TtsTier.PIPER -> NeuralUi(Check.OK, "Piper VITS · on standby",
            "SHA-256 verified · ${src(piper)}${mb(piper)}${rtf(piper)} · loads only when the AI answers a call")
        ready && tier == TtsTier.KOKORO -> NeuralUi(Check.OK, "Kokoro-82M · ready", "SHA-256 verified · ${src(kokoro)}${mb(kokoro)}${rtf(kokoro)}")
        ready && tier == TtsTier.PIPER -> NeuralUi(
            Check.OK, "Piper VITS · ready",
            when {
                kokoro.installed && !kokoro.intact -> "Kokoro failed its integrity check, using Piper"
                kokoro.installed && (kokoro.rtf ?: 0.0) > 0.8 -> "Kokoro too slow on this phone (RTF %.2f > 0.8), using Piper".format(kokoro.rtf)
                kokoro.installed -> "Low-memory device or Piper selected · ${src(piper)}${rtf(piper)}"
                else -> "Kokoro not installed · ${src(piper)}${mb(piper)}${rtf(piper)}"
            },
        )
        (kokoro.installed && !kokoro.intact) || (piper.installed && !piper.intact) -> NeuralUi(
            Check.FAIL, "Model integrity failed",
            listOf(kokoro, piper).first { it.installed && !it.intact }.detail + " · using system voice until re-imported",
        )
        !kokoro.installed && !piper.installed && packNote != null -> NeuralUi(Check.PENDING, "Neural voice on its way", "$packNote · using the system voice until then")
        !kokoro.installed && !piper.installed -> NeuralUi(Check.WARN, "No neural voice installed", "Using system voice · import a model in Rules › Voice style")
        else -> NeuralUi(Check.WARN, "System voice (fallback)", error ?: "Neural voice unavailable on this device")
    }
}
