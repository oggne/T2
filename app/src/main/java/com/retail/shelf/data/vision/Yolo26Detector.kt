package com.retail.shelf.data.vision

import android.content.Context
import android.graphics.Rect
import android.util.Log
import com.retail.shelf.domain.manager.SettingsManager
import com.retail.shelf.domain.model.DetectedObjectRaw
import com.retail.shelf.domain.model.VisionMode
import dagger.hilt.android.qualifiers.ApplicationContext
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.Tensor
import org.tensorflow.lite.gpu.CompatibilityList
import org.tensorflow.lite.gpu.GpuDelegate
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import javax.inject.Inject
import kotlin.math.roundToInt

/**
 * On-device YOLO26 end-to-end TFLite inference.
 * Uses GPU delegate (when supported) or CPU + XNNPACK and preallocated output buffers.
 */
class Yolo26Detector(
    private val context: Context,
    private val labelProvider: LabelProvider,
) {
    data class DetectionResult(
        val objects: List<DetectedObjectRaw>,
        val inferenceMs: Long,
    )

    private var interpreter: Interpreter? = null
    private var gpuDelegate: GpuDelegate? = null
    private var loadedMode: VisionMode? = null
    private var loadedUseGpu: Boolean? = null
    private var loadedCpuThreads: Int = -1
    private var cachedOutputs: MutableMap<Int, Any>? = null
    private var fallbackFloatInput: Array<Array<Array<FloatArray>>>? = null

    private val segmentationDecoder = Yolo26SegmentationDecoder()

    val isReady: Boolean get() = interpreter != null

    @Synchronized
    fun load(
        mode: VisionMode,
        useGpu: Boolean = true,
        cpuThreads: Int = 4,
    ): Boolean {
        val safeThreads = cpuThreads.coerceIn(1, 4)
        if (loadedMode == mode &&
            loadedUseGpu == useGpu &&
            loadedCpuThreads == safeThreads &&
            interpreter != null
        ) {
            return true
        }
        close()
        return try {
            val buffer = loadModelFile(mode.modelAssetPath)
            val interp = createInterpreter(buffer, mode, useGpu, safeThreads)
            interpreter = interp
            loadedMode = mode
            loadedUseGpu = useGpu
            loadedCpuThreads = safeThreads
            cachedOutputs = allocateOutputs(interp)
            logTensorInfo(mode)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load ${mode.modelAssetPath}", e)
            close()
            false
        }
    }

    private fun createInterpreter(
        buffer: MappedByteBuffer,
        mode: VisionMode,
        useGpu: Boolean,
        cpuThreads: Int,
    ): Interpreter {
        if (useGpu) {
            val compat = runCatching { CompatibilityList() }.getOrNull()
            if (compat != null && compat.isDelegateSupportedOnThisDevice) {
                val delegateAttempt = runCatching {
                    val delegate = GpuDelegate()
                    val options = Interpreter.Options().apply {
                        addDelegate(delegate)
                        setNumThreads(cpuThreads)
                    }
                    val interp = Interpreter(buffer, options)
                    gpuDelegate = delegate
                    Log.i(TAG, "Loaded ${mode.modelAssetPath} with GPU delegate ($cpuThreads threads)")
                    interp
                }
                if (delegateAttempt.isSuccess) {
                    return delegateAttempt.getOrThrow()
                } else {
                    Log.w(TAG, "GPU delegate failed for ${mode.modelAssetPath}, falling back to XNNPACK", delegateAttempt.exceptionOrNull())
                    runCatching { gpuDelegate?.close() }
                    gpuDelegate = null
                }
            }
        }

        val cpuOptions = Interpreter.Options().apply {
            setNumThreads(cpuThreads)
            setUseXNNPACK(true)
        }
        Log.i(TAG, "Loaded ${mode.modelAssetPath} with CPU + XNNPACK ($cpuThreads threads, useGpu=$useGpu)")
        return Interpreter(buffer, cpuOptions)
    }

    private var diagFrameCounter = 0

    @Synchronized
    fun detect(
        prepared: FramePreprocessor.PreparedFrame,
        mode: VisionMode,
        confidenceThreshold: Float = 0.42f,
    ): DetectionResult {
        val interp = interpreter ?: return DetectionResult(emptyList(), 0L)
        val outputs = cachedOutputs ?: allocateOutputs(interp).also { cachedOutputs = it }
        val start = System.currentTimeMillis()

        return try {
            val input = buildInput(interp, prepared)
            interp.runForMultipleInputsOutputs(arrayOf(input), outputs)

            val objects = if (mode.supportsSegmentation && outputs.size >= 2) {
                parseSegmentationOutputs(interp, outputs, prepared, confidenceThreshold)
            } else {
                parseDetectionOutput(interp, outputs.getValue(0), prepared, confidenceThreshold)
            }

            val elapsed = System.currentTimeMillis() - start
            diagFrameCounter++
            if (diagFrameCounter % 30 == 1) {
                Log.d(TAG, "${mode.name}: ${objects.size} objs in ${elapsed}ms")
            }

            DetectionResult(objects, elapsed)
        } catch (e: Exception) {
            Log.e(TAG, "Inference failed for ${mode.name}", e)
            DetectionResult(emptyList(), System.currentTimeMillis() - start)
        }
    }

    @Synchronized
    fun close() {
        runCatching { interpreter?.close() }
        interpreter = null
        runCatching { gpuDelegate?.close() }
        gpuDelegate = null
        cachedOutputs = null
        loadedMode = null
        loadedUseGpu = null
        loadedCpuThreads = -1
    }

    private fun logTensorInfo(mode: VisionMode) {
        val interp = interpreter ?: return
        val inTensor = interp.getInputTensor(0)
        Log.i(
            TAG,
            "Loaded ${mode.modelAssetPath}: in=${inTensor.dataType()} ${inTensor.shape().contentToString()} " +
                "outs=${interp.outputTensorCount}",
        )
    }

    private fun buildInput(interp: Interpreter, prepared: FramePreprocessor.PreparedFrame): Any {
        val tensor = interp.getInputTensor(0)
        val shape = tensor.shape()
        return when (tensor.dataType()) {
            DataType.FLOAT32 -> {
                if (shape.contentEquals(intArrayOf(1, INPUT_SIZE, INPUT_SIZE, 3))) {
                    prepared.buffer.duplicate().apply { rewind() }
                } else {
                    val input = fallbackFloatInput
                        ?: Array(1) { Array(INPUT_SIZE) { Array(INPUT_SIZE) { FloatArray(3) } } }
                            .also { fallbackFloatInput = it }
                    fillFloatInput(prepared.buffer, input)
                    input
                }
            }
            DataType.UINT8, DataType.INT8 -> {
                val q = tensor.quantizationParams()
                val input = Array(1) { Array(INPUT_SIZE) { Array(INPUT_SIZE) { ByteArray(3) } } }
                fillQuantizedInput(prepared.buffer, input, q.scale, q.zeroPoint)
                input
            }
            else -> prepared.buffer.duplicate().apply { rewind() }
        }
    }

    private fun allocateOutputs(interp: Interpreter): MutableMap<Int, Any> {
        val map = mutableMapOf<Int, Any>()
        for (i in 0 until interp.outputTensorCount) {
            val tensor = interp.getOutputTensor(i)
            val shape = tensor.shape()
            map[i] = when (tensor.dataType()) {
                DataType.UINT8, DataType.INT8 ->
                    Array(shape[0]) { Array(shape[1]) { ByteArray(shape[2]) } }
                else -> when (shape.size) {
                    3 -> Array(shape[0]) { Array(shape[1]) { FloatArray(shape[2]) } }
                    4 -> Array(shape[0]) { Array(shape[1]) { Array(shape[2]) { FloatArray(shape[3]) } } }
                    else -> FloatArray(shape.fold(1) { acc, v -> acc * v })
                }
            }
        }
        return map
    }

    private fun parseDetectionOutput(
        interp: Interpreter,
        output: Any,
        prepared: FramePreprocessor.PreparedFrame,
        threshold: Float,
    ): List<DetectedObjectRaw> {
        val tensor = interp.getOutputTensor(0)
        val batch = readOutputBatch(tensor, output)
        return parseDetections(batch, prepared, threshold)
    }

    private fun parseSegmentationOutputs(
        interp: Interpreter,
        outputs: Map<Int, Any>,
        prepared: FramePreprocessor.PreparedFrame,
        threshold: Float,
    ): List<DetectedObjectRaw> {
        val detTensor = interp.getOutputTensor(0)
        val protoTensor = interp.getOutputTensor(1)
        val batch = readOutputBatch(detTensor, outputs.getValue(0))
        val protoArray = readProtoTensor(protoTensor, outputs.getValue(1))
        val protoAccessor = Yolo26SegmentationDecoder.ArrayProtoAccessor(protoArray, protoTensor.shape())
        val rawRows = ArrayList<Pair<FloatArray, Rect>>()
        val candidates = ArrayList<RetailShelfFilter.RawBoxCandidate>()

        for (det in batch) {
            if (det.size < 6) continue
            val conf = det[4]
            if (conf < threshold) continue
            val classId = det[5].roundToInt().coerceAtLeast(0)
            val b = FramePreprocessor.mapBoxToBounds(det[0], det[1], det[2], det[3], prepared.meta)
            val rect = Rect(b[0], b[1], b[2], b[3])
            if (rect.width() <= 0 || rect.height() <= 0) continue
            val idx = rawRows.size
            rawRows.add(det to rect)
            candidates.add(
                RetailShelfFilter.RawBoxCandidate(
                    index = idx,
                    classId = classId,
                    left = rect.left,
                    top = rect.top,
                    right = rect.right,
                    bottom = rect.bottom,
                    confidence = conf,
                ),
            )
        }

        val keptIndices = RetailShelfFilter.filterAndDeduplicate(
            candidates = candidates,
            frameW = prepared.meta.srcWidth,
            frameH = prepared.meta.srcHeight,
            includePersons = SettingsManager.isOutfitScanEnabled,
        )

        val results = ArrayList<DetectedObjectRaw>(keptIndices.size)
        for (idx in keptIndices) {
            val (det, rect) = rawRows[idx]
            val conf = det[4]
            val classId = det[5].roundToInt().coerceAtLeast(0)
            val maskCoeffs = if (det.size > 6) det.copyOfRange(6, det.size) else floatArrayOf()
            val decoded = if (maskCoeffs.isNotEmpty()) {
                segmentationDecoder.decodeContour(maskCoeffs, protoAccessor, rect, prepared.meta)
            } else {
                Yolo26SegmentationDecoder.DecodedMask(Yolo26SegmentationDecoder.fallbackChamferContour(rect))
            }

            results.add(
                DetectedObjectRaw(
                    boundingBox = rect,
                    labels = listOf(labelProvider.labelFor(classId)),
                    confidence = conf,
                    classIndex = classId,
                    instanceMask = decoded.maskBitmap,
                    contourPoints = decoded.contourPoints,
                    maskBox = rect,
                ),
            )
        }
        return results
    }

    private fun parseDetections(
        batch: Array<FloatArray>,
        prepared: FramePreprocessor.PreparedFrame,
        threshold: Float,
    ): List<DetectedObjectRaw> {
        val rawRows = ArrayList<Pair<FloatArray, Rect>>()
        val candidates = ArrayList<RetailShelfFilter.RawBoxCandidate>()
        for (det in batch) {
            if (det.size < 6) continue
            val conf = det[4]
            if (conf < threshold) continue
            val classId = det[5].roundToInt().coerceAtLeast(0)
            val b = FramePreprocessor.mapBoxToBounds(det[0], det[1], det[2], det[3], prepared.meta)
            val rect = Rect(b[0], b[1], b[2], b[3])
            if (rect.width() <= 0 || rect.height() <= 0) continue
            val idx = rawRows.size
            rawRows.add(det to rect)
            candidates.add(
                RetailShelfFilter.RawBoxCandidate(
                    index = idx,
                    classId = classId,
                    left = rect.left,
                    top = rect.top,
                    right = rect.right,
                    bottom = rect.bottom,
                    confidence = conf,
                ),
            )
        }

        val keptIndices = RetailShelfFilter.filterAndDeduplicate(
            candidates = candidates,
            frameW = prepared.meta.srcWidth,
            frameH = prepared.meta.srcHeight,
            includePersons = SettingsManager.isOutfitScanEnabled,
        )

        val results = ArrayList<DetectedObjectRaw>(keptIndices.size)
        for (idx in keptIndices) {
            val (det, rect) = rawRows[idx]
            val conf = det[4]
            val classId = det[5].roundToInt().coerceAtLeast(0)
            results.add(
                DetectedObjectRaw(
                    boundingBox = rect,
                    labels = listOf(labelProvider.labelFor(classId)),
                    confidence = conf,
                    classIndex = classId,
                    contourPoints = Yolo26SegmentationDecoder.fallbackChamferContour(rect),
                ),
            )
        }
        return results
    }

    private fun readOutputBatch(tensor: Tensor, output: Any): Array<FloatArray> {
        val q = tensor.quantizationParams()
        if (output !is Array<*>) return emptyArray()
        @Suppress("UNCHECKED_CAST")
        val batch = output[0] as? Array<*> ?: return emptyArray()
        if (batch.isEmpty()) return emptyArray()
        return when (batch[0]) {
            is FloatArray -> {
                @Suppress("UNCHECKED_CAST")
                val floats = batch as Array<FloatArray>
                if (tensor.dataType() == DataType.FLOAT32) floats
                else floats.map { dequantizeRow(it, q.scale, q.zeroPoint) }.toTypedArray()
            }
            is ByteArray -> {
                @Suppress("UNCHECKED_CAST")
                (batch as Array<ByteArray>).map { dequantizeRow(it, q.scale, q.zeroPoint) }.toTypedArray()
            }
            else -> emptyArray()
        }
    }

    private fun readProtoTensor(tensor: Tensor, output: Any): Array<Array<FloatArray>> {
        val q = tensor.quantizationParams()
        @Suppress("UNCHECKED_CAST")
        val arr = output as Array<Array<Array<*>>>
        val raw = arr[0]
        return when (raw[0][0]) {
            is FloatArray -> {
                @Suppress("UNCHECKED_CAST")
                raw as Array<Array<FloatArray>>
            }
            is ByteArray -> {
                Array(raw.size) { c ->
                    Array(raw[c].size) { y ->
                        val row = raw[c][y] as ByteArray
                        dequantizeRow(row, q.scale, q.zeroPoint)
                    }
                }
            }
            else -> Array(0) { Array(0) { FloatArray(0) } }
        }
    }

    private fun dequantizeRow(row: ByteArray, scale: Float, zeroPoint: Int): FloatArray {
        return FloatArray(row.size) { i -> (row[i].toInt() - zeroPoint) * scale }
    }

    private fun dequantizeRow(row: FloatArray, scale: Float, zeroPoint: Int): FloatArray {
        if (scale == 0f || scale == 1f) return row
        return FloatArray(row.size) { i -> (row[i].toInt() - zeroPoint) * scale }
    }

    private fun fillFloatInput(src: ByteBuffer, dest: Array<Array<Array<FloatArray>>>) {
        src.rewind()
        for (y in 0 until INPUT_SIZE) {
            for (x in 0 until INPUT_SIZE) {
                dest[0][y][x][0] = src.getFloat()
                dest[0][y][x][1] = src.getFloat()
                dest[0][y][x][2] = src.getFloat()
            }
        }
    }

    private fun fillQuantizedInput(
        src: ByteBuffer,
        dest: Array<Array<Array<ByteArray>>>,
        scale: Float,
        zeroPoint: Int,
    ) {
        src.rewind()
        for (y in 0 until INPUT_SIZE) {
            for (x in 0 until INPUT_SIZE) {
                dest[0][y][x][0] = quantize(src.getFloat(), scale, zeroPoint)
                dest[0][y][x][1] = quantize(src.getFloat(), scale, zeroPoint)
                dest[0][y][x][2] = quantize(src.getFloat(), scale, zeroPoint)
            }
        }
    }

    private fun quantize(value: Float, scale: Float, zeroPoint: Int): Byte {
        if (scale == 0f) return 0
        return ((value / scale) + zeroPoint).roundToInt().coerceIn(-128, 127).toByte()
    }

    private fun loadModelFile(assetPath: String): MappedByteBuffer {
        context.assets.openFd(assetPath).use { fd ->
            FileInputStream(fd.fileDescriptor).use { stream ->
                return stream.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
            }
        }
    }

    companion object {
        private const val TAG = "Yolo26Detector"
        private const val INPUT_SIZE = 640
    }
}

class Yolo26DetectorFactory @Inject constructor(
    @ApplicationContext private val context: Context,
    private val labelProvider: LabelProvider,
) {
    fun create(): Yolo26Detector = Yolo26Detector(context, labelProvider)

    fun createShelfDetector(): ShelfProductDetector = ShelfProductDetector(context)

    fun createCyrillicRecognizer(): CyrillicLineRecognizer = CyrillicLineRecognizer(context)
}
