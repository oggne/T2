package com.retail.shelf.data.ar

import android.content.Context
import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Рисует 3D wireframe bounding box (параллелепипед) через GL_LINES.
 * 12 рёбер, центрирован в начале координат.
 */
class BoundingBoxRenderer {

    companion object {
        private const val TAG = "BoundingBoxRenderer"
        private const val COORDS_PER_VERTEX = 3
        private const val FLOAT_SIZE = 4

        // Рёбра единичного куба [-0.5..0.5] — 24 вершины (12 линий × 2 вершины)
        private val UNIT_BOX_LINES = floatArrayOf(
            // Нижняя грань
            -0.5f, -0.5f, -0.5f,   0.5f, -0.5f, -0.5f,
             0.5f, -0.5f, -0.5f,   0.5f, -0.5f,  0.5f,
             0.5f, -0.5f,  0.5f,  -0.5f, -0.5f,  0.5f,
            -0.5f, -0.5f,  0.5f,  -0.5f, -0.5f, -0.5f,
            // Верхняя грань
            -0.5f,  0.5f, -0.5f,   0.5f,  0.5f, -0.5f,
             0.5f,  0.5f, -0.5f,   0.5f,  0.5f,  0.5f,
             0.5f,  0.5f,  0.5f,  -0.5f,  0.5f,  0.5f,
            -0.5f,  0.5f,  0.5f,  -0.5f,  0.5f, -0.5f,
            // Вертикальные рёбра
            -0.5f, -0.5f, -0.5f,  -0.5f,  0.5f, -0.5f,
             0.5f, -0.5f, -0.5f,   0.5f,  0.5f, -0.5f,
             0.5f, -0.5f,  0.5f,   0.5f,  0.5f,  0.5f,
            -0.5f, -0.5f,  0.5f,  -0.5f,  0.5f,  0.5f,
        )
        private const val NUM_VERTICES = 24
    }

    private var program = 0
    private var positionAttrib = 0
    private var mvpMatrixUniform = 0
    private var colorUniform = 0
    private lateinit var vertexBuffer: FloatBuffer

    fun init(context: Context) {
        val vertSrc = ShaderUtil.loadShaderFromAssets(context, "box.vert")
        val fragSrc = ShaderUtil.loadShaderFromAssets(context, "box.frag")
        program = ShaderUtil.createProgram(vertSrc, fragSrc)

        positionAttrib = GLES30.glGetAttribLocation(program, "a_Position")
        mvpMatrixUniform = GLES30.glGetUniformLocation(program, "u_MVPMatrix")
        colorUniform = GLES30.glGetUniformLocation(program, "u_Color")

        vertexBuffer = ByteBuffer.allocateDirect(UNIT_BOX_LINES.size * FLOAT_SIZE)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        vertexBuffer.put(UNIT_BOX_LINES)
        vertexBuffer.position(0)

        ShaderUtil.checkGlError(TAG, "init")
    }

    /**
     * Рисует один 3D wireframe бокс.
     * @param mvpMatrix Model-View-Projection матрица (уже включает масштабирование под width/height/depth)
     * @param color RGBA цвет линий
     */
    fun draw(mvpMatrix: FloatArray, color: FloatArray) {
        GLES30.glUseProgram(program)

        GLES30.glUniformMatrix4fv(mvpMatrixUniform, 1, false, mvpMatrix, 0)
        GLES30.glUniform4fv(colorUniform, 1, color, 0)

        GLES30.glEnableVertexAttribArray(positionAttrib)
        vertexBuffer.position(0)
        GLES30.glVertexAttribPointer(
            positionAttrib, COORDS_PER_VERTEX, GLES30.GL_FLOAT,
            false, COORDS_PER_VERTEX * FLOAT_SIZE, vertexBuffer
        )

        GLES30.glLineWidth(3.0f)
        GLES30.glDrawArrays(GLES30.GL_LINES, 0, NUM_VERTICES)

        GLES30.glDisableVertexAttribArray(positionAttrib)

        ShaderUtil.checkGlError(TAG, "draw")
    }
}
