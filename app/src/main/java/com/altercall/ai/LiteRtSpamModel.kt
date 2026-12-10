package com.altercall.ai

import android.content.Context
import android.util.Log
import com.altercall.diagnostics.NativeGuard
import com.altercall.domain.SpamModel
import org.json.JSONObject
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

/**
 * LiteRT (TensorFlow Lite) metadata spam model: float32[1,14] -> float32[1,1].
 *
 * - memory-mapped from the uncompressed APK asset (no copy, no network)
 * - refuses to run if the asset's feature contract doesn't match [FeatureExtractor]
 * - single-threaded CPU interpreter; inference is ~20 µs for this size, so no delegate
 * - any failure returns null and [SpamRiskEngine] falls back to rules-only scoring
 */
class LiteRtSpamModel(private val context: Context) : SpamModel {

    @Volatile private var interpreter: Interpreter? = null
    @Volatile var status: Status = Status.NOT_LOADED
        private set

    enum class Status { NOT_LOADED, READY, MISSING, CONTRACT_MISMATCH, FAILED }

    @Synchronized
    fun load(): Status {
        if (interpreter != null) return status
        if (NativeGuard.isTripped(NativeGuard.Steps.LITERT)) {
            Log.w(TAG, "LiteRT crashed the app on this version; using rules-only scoring")
            status = Status.FAILED
            return status
        }
        status = try {
            val meta = JSONObject(context.assets.open(META).bufferedReader().use { it.readText() })
            val version = meta.getInt("feature_version")
            val features = meta.getJSONArray("features")
            val names = List(features.length()) { features.getString(it) }
            if (version != FeatureExtractor.VERSION || names != FeatureExtractor.NAMES) {
                Log.e(TAG, "Model feature contract v$version $names != app v${FeatureExtractor.VERSION}")
                Status.CONTRACT_MISMATCH
            } else {
                interpreter = NativeGuard.guard(NativeGuard.Steps.LITERT) { Interpreter(mapAsset(MODEL), Interpreter.Options().setNumThreads(1)) }
                Status.READY
            }
        } catch (e: java.io.FileNotFoundException) {
            Status.MISSING
        } catch (t: Throwable) {
            Log.e(TAG, "LiteRT load failed", t); Status.FAILED
        }
        return status
    }

    override fun score(features: FloatArray): Double? {
        val interp = interpreter ?: return null
        if (features.size != FeatureExtractor.SIZE) return null
        val out = Array(1) { FloatArray(1) }
        synchronized(interp) { NativeGuard.guard(NativeGuard.Steps.LITERT, crumb = false) { interp.run(arrayOf(features), out) } }
        return out[0][0].toDouble().takeIf { it.isFinite() }
    }

    private fun mapAsset(name: String): MappedByteBuffer =
        context.assets.openFd(name).use { fd ->
            FileInputStream(fd.fileDescriptor).channel.use { ch ->
                ch.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
            }
        }

    companion object {
        private const val TAG = "LiteRtSpamModel"
        const val MODEL = "spam_model.tflite"
        const val META = "spam_model.meta.json"
    }
}
