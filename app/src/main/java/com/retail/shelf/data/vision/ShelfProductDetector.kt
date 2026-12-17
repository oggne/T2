package com.retail.shelf.data.vision

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import com.retail.shelf.domain.model.DetectedObjectRaw
import java.nio.FloatBuffer
import kotlin.math.roundToInt

/**
 * ONNX Runtime детектор плотных полочных товаров (SKU-110K YOLOv11n, 640x640, 1 класс).
 */
class ShelfProductDetector(
    private val context: Context,
) {
    companion object {
        private const val TAG = "ShelfProductDetector"
        const val INPUT_SIZE = 640
        const val SHELF_OBJECT_CLASS = 1000
        private const val GUARD_PREFS = "shelf_detector_guard"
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
    private var inputName: String = "images"
    private var loadedThreads: Int = -1
    private var loadFailed: Boolean = false
    private var firstRunVerified: Boolean = false
    private var guardLoggedDisabled: Boolean = false
    private var lastPerfLogMs: Long = 0L
    private var outputScratch: FloatArray = FloatArray(5 * 8400)

    val isReady: Boolean
        get() = session != null

    @Synchronized
    fun ensureLoaded(cpuThreads: Int): Boolean {
        if (guardPrefs.getBoolean(KEY_DISABLED, false)) {
            if (!guardLoggedDisabled) {
                guardLoggedDisabled = true
                Log.w(TAG, "SKU110K disabled by persistent native-crash guard; using YOLO26 fallback")
            }
            loadFailed = true
            return false
        }
        if (guardPrefs.getBoolean(KEY_RUN_PENDING, false)) {
            guardPrefs.edit()
                .putBoolean(KEY_DISABLED, true)
                .putBoolean(KEY_RUN_PENDING, false)
                .commit()
            Log.w(TAG, "SKU110K disabled: previous native crash during first inference; falling back to YOLO26")
            loadFailed = true
            return false
        }

        val targetThreads = cpuThreads.coerceIn(1, 4)
        if (session != null && loadedThreads == targetThreads) return true
        if (loadFailed) return false

        val t0 = SystemClock.elapsedRealtime()
        return runCatching {
            closeSessionOnly()
            val ortEnv = env ?: OrtEnvironment.getEnvironment().also { env = it }
            val opts = OrtSession.SessionOptions().apply {
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                setIntraOpNumThreads(targetThreads)
                setInterOpNumThreads(1)
                runCatching { addConfigEntry("mlas.disable_kleidiai", "1") }
            }
            val modelBytes = context.assets.open(ModelAssetPaths.SKU110K_YOLO11N_640).use { it.readBytes() }
            val newSession = ortEnv.createSession(modelBytes, opts)
            opts.close()
            session = newSession
            inputName = newSession.inputNames.firstOrNull() ?: "images"
            loadedThreads = targetThreads
            val elapsed = SystemClock.elapsedRealtime() - t0
            Log.i(TAG, "Loaded SKU110K detector threads=$targetThreads in ${elapsed}ms")
            true
        }.getOrElse { err ->
            Log.w(TAG, "SKU110K detector load failed; falling back to YOLO26: ${err.message}", err)
            loadFailed = true
            closeSessionOnly()
            false
        }
    }

    @Synchronized
    fun detect(
        prepared: FramePreprocessor.PreparedFrame,
    ): Yolo26Detector.DetectionResult {
        val ortEnv = env ?: return Yolo26Detector.DetectionResult(emptyList(), 0L)
        val ortSession = session ?: return Yolo26Detector.DetectionResult(emptyList(), 0L)
        val nchw: FloatBuffer = prepared.nchwBuffer
            ?: return Yolo26Detector.DetectionResult(emptyList(), 0L)

        val t0 = SystemClock.elapsedRealtime()
        nchw.rewind()
        val shape = longArrayOf(1L, 3L, INPUT_SIZE.toLong(), INPUT_SIZE.toLong())
        val objects = runCatching {
            OnnxTensor.createTensor(ortEnv, nchw, shape).use { inputTensor ->
                if (!firstRunVerified) {
                    guardPrefs.edit().putBoolean(KEY_RUN_PENDING, true).commit()
                }
                ortSession.run(mapOf(inputName to inputTensor)).use { results ->
                    if (!firstRunVerified) {
                        firstRunVerified = true
                        guardPrefs.edit().putBoolean(KEY_RUN_PENDING, false).commit()
                        Log.i(TAG, "SKU110K first inference OK")
                    }
                    val outTensor = results[0] as? OnnxTensor ?: return@use emptyList()
                    val outShape = outTensor.info.shape
                    if (outShape.size < 3) return@use emptyList()
                    val channels = outShape[1].toInt()
                    val anchors = outShape[2].toInt()
                    val needed = channels * anchors
                    if (needed <= 0) return@use emptyList()
                    if (outputScratch.size != needed) {
                        outputScratch = FloatArray(needed)
                    }
                    val fb = outTensor.floatBuffer
                    fb.rewind()
                    fb.get(outputScratch, 0, needed)

                    val decoded = ShelfDetectionDecoder.decode(
                        flatOutput = outputScratch,
                        numChannels = channels,
                        numAnchors = anchors,
                        meta = prepared.meta,
                    )
                    decoded.map { box ->
                        val rect = Rect(
                            box.left.roundToInt().coerceIn(0, prepared.meta.srcWidth),
                            box.top.roundToInt().coerceIn(0, prepared.meta.srcHeight),
                            box.right.roundToInt().coerceIn(0, prepared.meta.srcWidth),
                            box.bottom.roundToInt().coerceIn(0, prepared.meta.srcHeight),
                        )
                        DetectedObjectRaw(
                            boundingBox = rect,
                            labels = listOf("товар"),
                            confidence = box.confidence,
                            classIndex = SHELF_OBJECT_CLASS,
                            contourPoints = Yolo26SegmentationDecoder.fallbackChamferContour(rect),
                        )
                    }
                }
            }
        }.getOrElse { err ->
            Log.w(TAG, "SKU110K inference error: ${err.message}")
            emptyList()
        }

        val elapsed = SystemClock.elapsedRealtime() - t0
        val nowMs = SystemClock.elapsedRealtime()
        if (nowMs - lastPerfLogMs >= 3000L) {
            lastPerfLogMs = nowMs
            Log.d(TAG, "SKU110K inference=${elapsed}ms objects=${objects.size}")
        }
        return Yolo26Detector.DetectionResult(
            objects = objects,
            inferenceMs = elapsed,
        )
    }

    private fun closeSessionOnly() {
        runCatching { session?.close() }
        session = null
        loadedThreads = -1
    }

    @Synchronized
    fun close() {
        closeSessionOnly()
        env = null
    }
}
