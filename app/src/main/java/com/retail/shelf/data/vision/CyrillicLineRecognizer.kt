package com.retail.shelf.data.vision

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Офлайн-распознаватель строк кириллицы (PaddleOCR PP-OCRv5 `eslav`, ONNX Runtime CPU).
 * Использует боксы строк от ML Kit, перечитывая русские слова, числа и единицы без латинской каши.
 */
class CyrillicLineRecognizer(
    private val context: Context,
) {
    companion object {
        private const val TAG = "CyrillicLineRecognizer"
        const val INPUT_HEIGHT = 48
        const val MIN_WIDTH = 32
        const val MAX_WIDTH = 384
        private const val GUARD_PREFS = "cyrillic_ocr_guard"
        private const val KEY_RUN_PENDING = "first_run_pending"
        private const val KEY_DISABLED = "disabled_after_crash"

        fun resetCrashGuard(context: Context) {
            context.applicationContext
                .getSharedPreferences(GUARD_PREFS, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_RUN_PENDING)
                .remove(KEY_DISABLED)
                .commit()
        }
    }

    private val guardPrefs by lazy {
        context.applicationContext.getSharedPreferences(GUARD_PREFS, Context.MODE_PRIVATE)
    }

    private var env: OrtEnvironment? = null
    private var session: OrtSession? = null
    private var vocab: List<String> = emptyList()
    private var inputName: String = "x"
    private var loadFailed: Boolean = false
    private var firstRunVerified: Boolean = false
    private var guardLoggedDisabled: Boolean = false

    @Synchronized
    fun ensureLoaded(): Boolean {
        if (guardPrefs.getBoolean(KEY_DISABLED, false)) {
            if (!guardLoggedDisabled) {
                guardLoggedDisabled = true
                Log.w(TAG, "Cyrillic OCR disabled by persistent native-crash guard")
            }
            loadFailed = true
            return false
        }
        if (guardPrefs.getBoolean(KEY_RUN_PENDING, false)) {
            guardPrefs.edit()
                .putBoolean(KEY_DISABLED, true)
                .putBoolean(KEY_RUN_PENDING, false)
                .commit()
            Log.w(TAG, "Cyrillic OCR disabled: previous native crash during first inference")
            loadFailed = true
            return false
        }
        if (session != null && vocab.isNotEmpty()) return true
        if (loadFailed) return false

        val t0 = SystemClock.elapsedRealtime()
        return runCatching {
            val dictLines = context.assets.open(ModelAssetPaths.ESLAV_OCR_DICT)
                .bufferedReader(Charsets.UTF_8)
                .use { it.readLines() }
            vocab = CyrillicOcrDecoder.buildVocab(dictLines)

            val ortEnv = env ?: OrtEnvironment.getEnvironment().also { env = it }
            val opts = OrtSession.SessionOptions().apply {
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                setIntraOpNumThreads(2)
                setInterOpNumThreads(1)
                runCatching { addConfigEntry("mlas.disable_kleidiai", "1") }
            }
            val modelBytes = context.assets.open(ModelAssetPaths.ESLAV_OCR_REC_ONNX).use { it.readBytes() }
            val newSession = ortEnv.createSession(modelBytes, opts)
            opts.close()
            session = newSession
            inputName = newSession.inputNames.firstOrNull() ?: "x"
            val elapsed = SystemClock.elapsedRealtime() - t0
            Log.i(TAG, "Loaded Cyrillic OCR recognizer vocab=${vocab.size} in ${elapsed}ms")
            true
        }.getOrElse { err ->
            Log.w(TAG, "Cyrillic OCR load failed: ${err.message}", err)
            loadFailed = true
            closeSessionOnly()
            false
        }
    }

    @Synchronized
    fun recognizeLine(sourceBitmap: Bitmap, box: Rect): CyrillicOcrDecoder.DecodedLine? {
        if (!ensureLoaded() || sourceBitmap.isRecycled) return null
        val ortEnv = env ?: return null
        val ortSession = session ?: return null
        val activeVocab = vocab
        if (activeVocab.isEmpty()) return null

        val srcW = sourceBitmap.width
        val srcH = sourceBitmap.height
        if (srcW < 16 || srcH < 16) return null

        val padX = max(3, (box.width() * 0.06f).roundToInt())
        val padY = max(3, (box.height() * 0.12f).roundToInt())
        val left = (box.left - padX).coerceIn(0, srcW - 1)
        val top = (box.top - padY).coerceIn(0, srcH - 1)
        val right = (box.right + padX).coerceIn(left + 1, srcW)
        val bottom = (box.bottom + padY).coerceIn(top + 1, srcH)
        val cropW = right - left
        val cropH = bottom - top
        if (cropW < 10 || cropH < 8) return null

        val targetW = (cropW * INPUT_HEIGHT.toFloat() / cropH)
            .roundToInt()
            .coerceIn(MIN_WIDTH, MAX_WIDTH)

        var cropped: Bitmap? = null
        var scaled: Bitmap? = null
        try {
            cropped = Bitmap.createBitmap(sourceBitmap, left, top, cropW, cropH)
            scaled = Bitmap.createScaledBitmap(cropped, targetW, INPUT_HEIGHT, true)
            if (scaled !== cropped && !cropped.isRecycled) {
                cropped.recycle()
                cropped = null
            }

            val totalPx = targetW * INPUT_HEIGHT
            val pixels = IntArray(totalPx)
            scaled.getPixels(pixels, 0, targetW, 0, 0, targetW, INPUT_HEIGHT)

            val nchw = FloatArray(3 * totalPx)
            val plane2 = totalPx * 2
            val inv255 = 1f / 255f
            for (i in 0 until totalPx) {
                val p = pixels[i]
                val r = ((p shr 16) and 0xFF) * inv255
                val g = ((p shr 8) and 0xFF) * inv255
                val b = (p and 0xFF) * inv255
                // PaddleOCR NCHW BGR normalized to [-1, 1]
                nchw[i] = (b - 0.5f) * 2f
                nchw[totalPx + i] = (g - 0.5f) * 2f
                nchw[plane2 + i] = (r - 0.5f) * 2f
            }

            val shape = longArrayOf(1L, 3L, INPUT_HEIGHT.toLong(), targetW.toLong())
            return OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(nchw), shape).use { inputTensor ->
                if (!firstRunVerified) {
                    guardPrefs.edit().putBoolean(KEY_RUN_PENDING, true).commit()
                }
                ortSession.run(mapOf(inputName to inputTensor)).use { results ->
                    if (!firstRunVerified) {
                        firstRunVerified = true
                        guardPrefs.edit().putBoolean(KEY_RUN_PENDING, false).commit()
                        Log.i(TAG, "Cyrillic OCR first inference OK")
                    }
                    val outTensor = results[0] as? OnnxTensor ?: return@use null
                    val outShape = outTensor.info.shape
                    if (outShape.size < 3) return@use null
                    val seqLen = outShape[1].toInt()
                    val numClasses = outShape[2].toInt()
                    val needed = seqLen * numClasses
                    if (needed <= 0) return@use null
                    val outFlat = FloatArray(needed)
                    val fb = outTensor.floatBuffer
                    fb.rewind()
                    fb.get(outFlat, 0, needed)
                    CyrillicOcrDecoder.decodeCtc(outFlat, seqLen, numClasses, activeVocab)
                }
            }
        } catch (err: Exception) {
            Log.w(TAG, "Cyrillic OCR inference error: ${err.message}")
            return null
        } finally {
            if (scaled != null && !scaled.isRecycled) scaled.recycle()
            if (cropped != null && !cropped.isRecycled) cropped.recycle()
        }
    }

    private fun closeSessionOnly() {
        runCatching { session?.close() }
        session = null
    }

    @Synchronized
    fun close() {
        closeSessionOnly()
        env = null
    }
}
