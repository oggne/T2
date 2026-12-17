package com.retail.shelf.data.vision

import android.graphics.Bitmap
import android.graphics.Rect
import com.retail.shelf.domain.model.Point2D
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Decodes YOLO26-seg mask coefficients + prototype tensor into a smooth closed silhouette contour.
 *
 * Supports both NHWC `[1, H, W, C]` (default from onnx2tf) and NCHW `[1, C, H, W]` proto tensors,
 * computing the mask dot-product strictly inside the bounding-box ROI in proto space.
 */
class Yolo26SegmentationDecoder(
    private val inputSize: Int = 640,
) {
    data class DecodedMask(
        val contourPoints: List<Point2D>,
        val maskBitmap: Bitmap? = null,
    )

    interface ProtoAccessor {
        val channels: Int
        val height: Int
        val width: Int
        fun get(c: Int, y: Int, x: Int): Float
    }

    class ArrayProtoAccessor(
        private val data: Array<Array<FloatArray>>,
        shape: IntArray,
    ) : ProtoAccessor {
        private val isNchw: Boolean
        override val channels: Int
        override val height: Int
        override val width: Int

        init {
            if (shape.size == 4) {
                // Distinguish [1, 32, 160, 160] vs [1, 160, 160, 32]
                isNchw = shape[1] <= 64 && shape[2] > 64
                if (isNchw) {
                    channels = shape[1]
                    height = shape[2]
                    width = shape[3]
                } else {
                    height = shape[1]
                    width = shape[2]
                    channels = shape[3]
                }
            } else {
                isNchw = true
                channels = data.size
                height = data.firstOrNull()?.size ?: 0
                width = data.firstOrNull()?.firstOrNull()?.size ?: 0
            }
        }

        override fun get(c: Int, y: Int, x: Int): Float {
            return if (isNchw) data[c][y][x] else data[y][x][c]
        }
    }

    fun decodeContour(
        coefficients: FloatArray,
        proto: ProtoAccessor,
        box: Rect,
        meta: FramePreprocessor.LetterboxMeta,
    ): DecodedMask {
        return decodeContour(
            coefficients = coefficients,
            proto = proto,
            boxLeft = box.left,
            boxTop = box.top,
            boxRight = box.right,
            boxBottom = box.bottom,
            meta = meta,
        )
    }

    fun decodeContour(
        coefficients: FloatArray,
        proto: ProtoAccessor,
        boxLeft: Int,
        boxTop: Int,
        boxRight: Int,
        boxBottom: Int,
        meta: FramePreprocessor.LetterboxMeta,
    ): DecodedMask {
        val boxW = boxRight - boxLeft
        val boxH = boxBottom - boxTop
        if (coefficients.isEmpty() || proto.channels == 0 || proto.height == 0 || proto.width == 0 || boxW <= 0 || boxH <= 0) {
            return DecodedMask(fallbackChamferContour(boxLeft, boxTop, boxRight, boxBottom))
        }

        val protoW = proto.width
        val protoH = proto.height
        val scaleProtoX = protoW.toFloat() / inputSize.toFloat()
        val scaleProtoY = protoH.toFloat() / inputSize.toFloat()

        // Map image-space bounding box -> model-space (0..640) -> proto-space (0..160)
        val mx1 = boxLeft * meta.scale + meta.padX
        val my1 = boxTop * meta.scale + meta.padY
        val mx2 = boxRight * meta.scale + meta.padX
        val my2 = boxBottom * meta.scale + meta.padY

        val rx1 = floor(mx1 * scaleProtoX).toInt().coerceIn(0, protoW - 1)
        val ry1 = floor(my1 * scaleProtoY).toInt().coerceIn(0, protoH - 1)
        val rx2 = ceil(mx2 * scaleProtoX).toInt().coerceIn(rx1, protoW - 1)
        val ry2 = ceil(my2 * scaleProtoY).toInt().coerceIn(ry1, protoH - 1)

        val roiW = rx2 - rx1 + 1
        val roiH = ry2 - ry1 + 1
        if (roiW < 2 || roiH < 2) {
            return DecodedMask(fallbackChamferContour(boxLeft, boxTop, boxRight, boxBottom))
        }

        val nm = min(coefficients.size, proto.channels)
        // Add a 1-pixel false border around ROI so boundary tracing stays bounded and closed.
        val padW = roiW + 2
        val padH = roiH + 2
        val fg = BooleanArray(padW * padH)
        var fgCount = 0

        for (ly in 0 until roiH) {
            val py = ry1 + ly
            val rowOffset = (ly + 1) * padW
            for (lx in 0 until roiW) {
                val px = rx1 + lx
                var sum = 0f
                for (c in 0 until nm) {
                    sum += coefficients[c] * proto.get(c, py, px)
                }
                // logit > 0 <=> sigmoid(logit) > 0.5
                if (sum > 0f) {
                    fg[rowOffset + lx + 1] = true
                    fgCount++
                }
            }
        }

        if (fgCount < 4) {
            return DecodedMask(fallbackChamferContour(boxLeft, boxTop, boxRight, boxBottom))
        }

        val tracedPadPoints = traceMooreBoundary(fg, padW, padH)
        if (tracedPadPoints.size < 6) {
            return DecodedMask(fallbackChamferContour(boxLeft, boxTop, boxRight, boxBottom))
        }

        // Convert padded ROI coords -> image coords
        val rawImagePoints = tracedPadPoints.map { (gx, gy) ->
            val px = rx1 + (gx - 1) + 0.5f
            val py = ry1 + (gy - 1) + 0.5f
            val imgX = ((px / scaleProtoX) - meta.padX) / meta.scale
            val imgY = ((py / scaleProtoY) - meta.padY) / meta.scale
            Point2D(
                x = imgX.coerceIn(boxLeft.toFloat(), boxRight.toFloat()),
                y = imgY.coerceIn(boxTop.toFloat(), boxBottom.toFloat()),
            )
        }

        val simplified = simplifyRadial(rawImagePoints, minDistPx = max(4f, min(boxW, boxH) * 0.03f), maxPoints = 40)
        val smoothed = if (simplified.size >= 4) chaikinClosed(simplified) else simplified
        return DecodedMask(contourPoints = if (smoothed.size >= 4) smoothed else fallbackChamferContour(boxLeft, boxTop, boxRight, boxBottom))
    }

    /**
     * Moore-neighbor boundary tracing on a 1px-padded binary grid.
     */
    private fun traceMooreBoundary(fg: BooleanArray, w: Int, h: Int): List<Pair<Int, Int>> {
        var startX = -1
        var startY = -1
        outer@ for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                if (fg[y * w + x]) {
                    startX = x
                    startY = y
                    break@outer
                }
            }
        }
        if (startX == -1) return emptyList()

        // 8-neighbors clockwise starting from West
        val dx = intArrayOf(-1, -1, 0, 1, 1, 1, 0, -1)
        val dy = intArrayOf(0, -1, -1, -1, 0, 1, 1, 1)

        val boundary = ArrayList<Pair<Int, Int>>(64)
        var cx = startX
        var cy = startY
        var enterDir = 0 // came from West (which is guaranteed background)
        val maxSteps = w * h * 2

        for (step in 0 until maxSteps) {
            boundary.add(cx to cy)
            var found = false
            var nextDir = (enterDir + 1) and 7
            for (i in 0 until 8) {
                val dir = (nextDir + i) and 7
                val nx = cx + dx[dir]
                val ny = cy + dy[dir]
                if (nx in 0 until w && ny in 0 until h && fg[ny * w + nx]) {
                    // Next backtrack direction is opposite of entry direction into (nx, ny)
                    val prevDir = (dir + 4) and 7
                    cx = nx
                    cy = ny
                    enterDir = prevDir
                    found = true
                    break
                }
            }
            if (!found) break
            if (cx == startX && cy == startY && boundary.size > 2) {
                break
            }
        }
        return boundary
    }

    private fun simplifyRadial(points: List<Point2D>, minDistPx: Float, maxPoints: Int): List<Point2D> {
        if (points.size <= 6) return points
        val out = ArrayList<Point2D>(min(points.size, maxPoints))
        var last = points.first()
        out.add(last)
        for (i in 1 until points.size) {
            val p = points[i]
            if (hypot((p.x - last.x).toDouble(), (p.y - last.y).toDouble()) >= minDistPx) {
                out.add(p)
                last = p
            }
        }
        if (out.size > maxPoints) {
            val step = out.size.toFloat() / maxPoints.toFloat()
            return List(maxPoints) { idx -> out[(idx * step).toInt().coerceIn(0, out.lastIndex)] }
        }
        return out
    }

    private fun chaikinClosed(points: List<Point2D>): List<Point2D> {
        if (points.size < 4) return points
        val out = ArrayList<Point2D>(points.size * 2)
        for (i in points.indices) {
            val p0 = points[i]
            val p1 = points[(i + 1) % points.size]
            out.add(Point2D(0.75f * p0.x + 0.25f * p1.x, 0.75f * p0.y + 0.25f * p1.y))
            out.add(Point2D(0.25f * p0.x + 0.75f * p1.x, 0.25f * p0.y + 0.75f * p1.y))
        }
        return out
    }

    companion object {
        fun fallbackChamferContour(box: Rect): List<Point2D> =
            fallbackChamferContour(box.left, box.top, box.right, box.bottom)

        fun fallbackChamferContour(left: Int, top: Int, right: Int, bottom: Int): List<Point2D> {
            val l = left.toFloat()
            val t = top.toFloat()
            val r = right.toFloat()
            val b = bottom.toFloat()
            val cx = min(max(1, right - left), max(1, bottom - top)) * 0.14f
            return listOf(
                Point2D(l + cx, t),
                Point2D(r - cx, t),
                Point2D(r, t + cx),
                Point2D(r, b - cx),
                Point2D(r - cx, b),
                Point2D(l + cx, b),
                Point2D(l, b - cx),
                Point2D(l, t + cx),
            )
        }
    }
}
