package com.altercall.ai.tts

import android.content.Context
import android.util.Log
import com.google.android.play.core.assetpacks.AssetPackManagerFactory
import com.google.android.play.core.assetpacks.model.AssetPackStatus
import com.google.android.play.core.ktx.requestFetch
import com.google.android.play.core.ktx.requestPackStates
import java.io.File

/**
 * The voice models' Play asset pack ("tts_assets", fast-follow since 1.2.0).
 *
 * Play installs the app without the models and downloads this pack right after, on its own. Callion never downloads
 * anything itself and has no INTERNET permission: the Play Store app does the transfer and hands the files over. Until
 * the pack is there, the AI speaks with the system voice. Sideloaded builds carry the models inside the APK and never
 * use this class's results (the pack simply isn't found).
 */
class VoicePack(private val context: Context) {

    private val manager by lazy { runCatching { AssetPackManagerFactory.getInstance(context) }.getOrNull() }

    /** The pack's assets folder on this phone once Play has delivered it, else null. Cheap: no IPC. */
    fun assetsDir(): File? = runCatching {
        manager?.getPackLocation(PACK)?.assetsPath()?.let(::File)?.takeIf { it.isDirectory }
    }.getOrNull()

    /** Where the pack is, in words, for Shield's readiness card. Null when it isn't a Play install. */
    suspend fun describe(): String? = runCatching {
        val m = manager ?: return null
        val st = m.requestPackStates(listOf(PACK)).packStates()[PACK] ?: return null
        when (st.status()) {
            AssetPackStatus.COMPLETED -> null
            AssetPackStatus.PENDING, AssetPackStatus.DOWNLOADING, AssetPackStatus.TRANSFERRING ->
                "Google Play is downloading the voices (${percent(st.bytesDownloaded(), st.totalBytesToDownload())}%)"
            AssetPackStatus.WAITING_FOR_WIFI -> "Voices download from Google Play on Wi-Fi"
            AssetPackStatus.NOT_INSTALLED, AssetPackStatus.FAILED, AssetPackStatus.CANCELED -> "Voices not downloaded yet"
            else -> null
        }
    }.getOrNull()

    /**
     * Fast-follow packs arrive by themselves; this only nudges Play when the pack is missing (a failed or cleared
     * download). A sideloaded app gets an error from Play here, which is ignored.
     */
    suspend fun requestIfMissing() {
        if (assetsDir() != null) return
        runCatching { manager?.requestFetch(listOf(PACK)) }
            .onFailure { Log.i(TAG, "voice pack not available from Play: ${it.javaClass.simpleName}") }
    }

    private fun percent(done: Long, total: Long) = if (total <= 0) 0 else (done * 100 / total).toInt().coerceIn(0, 100)

    companion object {
        const val PACK = "tts_assets"
        private const val TAG = "VoicePack"
    }
}
