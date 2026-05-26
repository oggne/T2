package com.retail.shelf.data.ar

import android.content.Context
import android.opengl.GLES30
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Рисует статический Terminator-стиль HUD-оверлей в screen-space:
 * сетка, угловые маркеры, перекрестие.
 * Рисуется последним, без depth test, в ортографической проекции.
 */
class HudOverlayRenderer {

    companion object {
        private const val TAG = "HudOverlayRenderer"
        private const val FLOAT_SIZE = 4
        private const val GRID_STEP_PX = 120f     // Шаг сетки в пикселях
        private const val CORNER_LENGTH_PX = 80f   // Длина угловых линий
        private const val CROSSHAIR_SIZE_PX = 20f  // Размер перекрестия
    }

    private var program = 0
    private var positionAttrib = 0
    private var projMatrixUniform = 0
    private var colorUniform = 0

    fun init(context: Context) {
        val vertSrc = ShaderUtil.loadShaderFromAssets(context, "hud.vert")
        val fragSrc = ShaderUtil.loadShaderFromAssets(context, "hud.frag")
        program = ShaderUtil.createProgram(vertSrc, fragSrc)

        positionAttrib = GLES30.glGetAttribLocation(program, "a_Position")
        projMatrixUniform = GLES30.glGetUniformLocation(program, "u_ProjMatrix")
        colorUniform = GLES30.glGetUniformLocation(program, "u_Color")

        ShaderUtil.checkGlError(TAG, "init")
    }

    fun draw(viewportWidth: Int, viewportHeight: Int) {
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)

        GLES30.glUseProgram(program)

        // Ортографическая проекция (screen-space: 0,0 = bottom-left)
        val orthoMatrix = FloatArray(16)
        Matrix.orthoM(orthoMatrix, 0, 0f, viewportWidth.toFloat(), 0f, viewportHeight.toFloat(), -1f, 1f)
        GLES30.glUniformMatrix4fv(projMatrixUniform, 1, false, orthoMatrix, 0)

        val w = viewportWidth.toFloat()
        val h = viewportHeight.toFloat()

        // 1. Сетка (красная, полупрозрачная)
        drawGrid(w, h)

        // 2. Угловые маркеры
        drawCorners(w, h)

        // 3. Перекрестие
        drawCrosshair(w, h)

        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)

        ShaderUtil.checkGlError(TAG, "draw")
    }

    private fun drawGrid(w: Float, h: Float) {
        GLES30.glUniform4f(colorUniform, 1.0f, 0.0f, 0.0f, 0.15f) // Красный, alpha 0.15
        GLES30.glLineWidth(1.0f)

        val lines = mutableListOf<Float>()

        // Вертикальные линии
        var x = GRID_STEP_PX
        while (x < w) {
            lines.add(x); lines.add(0f)
            lines.add(x); lines.add(h)
            x += GRID_STEP_PX
        }

        // Горизонтальные линии
        var y = GRID_STEP_PX
        while (y < h) {
            lines.add(0f); lines.add(y)
            lines.add(w);  lines.add(y)
            y += GRID_STEP_PX
        }

        if (lines.isNotEmpty()) {
            drawLines(lines.toFloatArray())
        }
    }

    private fun drawCorners(w: Float, h: Float) {
        GLES30.glUniform4f(colorUniform, 1.0f, 0.0f, 0.0f, 0.6f) // Красный, alpha 0.6
        GLES30.glLineWidth(4.0f)

        val cl = CORNER_LENGTH_PX
        val lines = floatArrayOf(
            // Bottom-Left (экранные координаты: 0,0 = bottom-left)
            0f, 0f, cl, 0f,
            0f, 0f, 0f, cl,
            // Bottom-Right
            w, 0f, w - cl, 0f,
            w, 0f, w, cl,
            // Top-Left
            0f, h, cl, h,
            0f, h, 0f, h - cl,
            // Top-Right
            w, h, w - cl, h,
            w, h, w, h - cl,
        )

        drawLines(lines)
    }

    private fun drawCrosshair(w: Float, h: Float) {
        GLES30.glUniform4f(colorUniform, 1.0f, 0.0f, 0.0f, 0.6f)
        GLES30.glLineWidth(2.0f)

        val cx = w / 2f
        val cy = h / 2f
        val s = CROSSHAIR_SIZE_PX

        val lines = floatArrayOf(
            cx - s, cy, cx + s, cy,
            cx, cy - s, cx, cy + s,
        )

        drawLines(lines)
    }

    private fun drawLines(coords: FloatArray) {
        val buffer: FloatBuffer = ByteBuffer.allocateDirect(coords.size * FLOAT_SIZE)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        buffer.put(coords)
        buffer.position(0)

        GLES30.glEnableVertexAttribArray(positionAttrib)
        GLES30.glVertexAttribPointer(positionAttrib, 2, GLES30.GL_FLOAT, false, 0, buffer)
        GLES30.glDrawArrays(GLES30.GL_LINES, 0, coords.size / 2)
        GLES30.glDisableVertexAttribArray(positionAttrib)
    }
}
