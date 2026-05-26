package com.retail.shelf.data.vision

import android.content.Context
import android.util.Log
import com.retail.shelf.domain.model.DetectedObjectRaw
import com.retail.shelf.domain.model.VisionMode
import dagger.hilt.android.qualifiers.ApplicationContext
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.Tensor
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import javax.inject.Inject
import kotlin.math.roundToInt

/**
 * On-device YOLO26 end-to-end TFLite inference.
 * Uses float32 exports (int8 onnx2tf exports are unstable on mobile).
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
    private var loadedMode: VisionMode? = null
    private val preprocessor = FramePreprocessor()
    private val segmentationDecoder = Yolo26SegmentationDecoder()

    val isReady: Boolean get() = interpreter != null

    @Synchronized
    fun load(mode: VisionMode): Boolean {
        if (loadedMode == mode && interpreter != null) return true
        close()
        return try {
            val buffer = loadModelFile(mode.modelAssetPath)
            interpreter = Interpreter(buffer, Interpreter.Options().apply { setNumThreads(4) })
            loadedMode = mode
            logTensorInfo(mode)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load ${mode.modelAssetPath}", e)
            false
        }
    }

    fun detect(
        prepared: FramePreprocessor.PreparedFrame,
        mode: VisionMode,
        confidenceThreshold: Float = 0.25f,
    ): DetectionResult {
        val interp = interpreter ?: return DetectionResult(emptyList(), 0L)
        val start = System.currentTimeMillis()

        return try {
            val input = buildInput(interp, prepared)
            val outputs = allocateOutputs(interp)
            interp.runForMultipleInputsOutputs(arrayOf(input), outputs)

            val objects = if (mode.supportsSegmentation && outputs.size >= 2) {
                parseSegmentationOutputs(interp, outputs, prepared, confidenceThreshold)
            } else {
                parseDetectionOutput(interp, outputs.getValue(0), prepared, confidenceThreshold)
            }

            Log.d(TAG, "${mode.name}: ${objects.size} objects in ${System.currentTimeMillis() - start}ms")
            DetectionResult(objects, System.currentTimeMillis() - start)
        } catch (e: Exception) {
            Log.e(TAG, "Inference failed for ${mode.name}", e)
            DetectionResult(emptyList(), System.currentTimeMillis() - start)
        }
    }

    @Synchronized
    fun close() {
        interpreter?.close()
        interpreter = null
        loadedMode = null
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
                    val input = Array(1) { Array(INPUT_SIZE) { Array(INPUT_SIZE) { FloatArray(3) } } }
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

    private fun allocateOutputs(interp: Interpreter): Map<Int, Any> {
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
        val proto = readProtoTensor(protoTensor, outputs.getValue(1))
        val results = mutableListOf<DetectedObjectRaw>()

        for (det in batch) {
            if (det.size < 6) continue
            val conf = det[4]
            if (conf < threshold) continue
            val classId = det[5].roundToInt().coerceAtLeast(0)
            val rect = preprocessor.mapBoxToImage(det[0], det[1], det[2], det[3], prepared.meta)
            if (rect.width() <= 0 || rect.height() <= 0) continue

            val maskCoeffs = if (det.size > 6) det.copyOfRange(6, det.size) else floatArrayOf()
            val mask = if (maskCoeffs.isNotEmpty()) {
                segmentationDecoder.decodeMask(maskCoeffs, proto, rect, prepared.meta)
            } else {
                null
            }

            results.add(
                DetectedObjectRaw(
                    boundingBox = rect,
                    labels = listOf(labelProvider.labelFor(classId)),
                    confidence = conf,
                    classIndex = classId,
                    instanceMask = mask,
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
        val results = mutableListOf<DetectedObjectRaw>()
        for (det in batch) {
            if (det.size < 6) continue
            val conf = det[4]
            if (conf < threshold) continue
            val classId = det[5].roundToInt().coerceAtLeast(0)
            val rect = preprocessor.mapBoxToImage(det[0], det[1], det[2], det[3], prepared.meta)
            if (rect.width() <= 0 || rect.height() <= 0) continue
            results.add(
                DetectedObjectRaw(
                    boundingBox = rect,
                    labels = listOf(labelProvider.labelFor(classId)),
                    confidence = conf,
                    classIndex = classId,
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
}
