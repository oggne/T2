package com.retail.shelf

import com.retail.shelf.data.vision.FramePreprocessor
import com.retail.shelf.data.vision.Yolo26SegmentationDecoder
import org.junit.Assert.assertTrue
import org.junit.Test

class Yolo26SegmentationDecoderTest {

    private fun buildTestProto(isNchw: Boolean): Pair<Array<Array<FloatArray>>, IntArray> {
        val channels = 4
        val size = 160
        // Object foreground in proto coords x in [40..80], y in [40..80]
        return if (isNchw) {
            val arr = Array(channels) { c ->
                Array(size) { y ->
                    FloatArray(size) { x ->
                        if (c == 0) {
                            if (x in 40..80 && y in 40..80) 4f else -4f
                        } else {
                            0f
                        }
                    }
                }
            }
            arr to intArrayOf(1, channels, size, size)
        } else {
            val arr = Array(size) { y ->
                Array(size) { x ->
                    FloatArray(channels) { c ->
                        if (c == 0) {
                            if (x in 40..80 && y in 40..80) 4f else -4f
                        } else {
                            0f
                        }
                    }
                }
            }
            arr to intArrayOf(1, size, size, channels)
        }
    }

    @Test
    fun `decodeContour supports NHWC and NCHW and stays inside box`() {
        val decoder = Yolo26SegmentationDecoder(inputSize = 640)
        // 640x480 letterboxed into 640x640 -> scale=1.0, padX=0, padY=80
        val meta = FramePreprocessor.LetterboxMeta(
            scale = 1.0f,
            padX = 0f,
            padY = 80f,
            srcWidth = 640,
            srcHeight = 480,
        )
        val coeffs = floatArrayOf(1f, 0f, 0f, 0f)
        // Proto [40..80] corresponds to model [160..320], image x=[160..320], y=[80..240]
        val boxL = 140
        val boxT = 60
        val boxR = 340
        val boxB = 260

        for (isNchw in listOf(false, true)) {
            val (arr, shape) = buildTestProto(isNchw)
            val accessor = Yolo26SegmentationDecoder.ArrayProtoAccessor(arr, shape)
            val decoded = decoder.decodeContour(coeffs, accessor, boxL, boxT, boxR, boxB, meta)

            assertTrue("Expected smoothed contour >= 8 points (isNchw=$isNchw)", decoded.contourPoints.size >= 8)
            for (pt in decoded.contourPoints) {
                assertTrue("pt.x=${pt.x} out of box", pt.x in boxL.toFloat()..boxR.toFloat())
                assertTrue("pt.y=${pt.y} out of box", pt.y in boxT.toFloat()..boxB.toFloat())
            }
        }
    }
}
