package com.retail.shelf.data.ar

import android.content.Context
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLES30
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Рендерит камерный фон ARCore через OES-текстуру поверх fullscreen quad.
 * Поддерживает красный оттенок "Терминатор" через uniform u_RedTint.
 */
class BackgroundRenderer {

    companion object {
        private const val TAG = "BackgroundRenderer"
        private const val COORDS_PER_VERTEX = 2
        private const val TEXCOORDS_PER_VERTEX = 2
        private const val FLOAT_SIZE = 4

        // Fullscreen quad в NDC (normalized device coordinates)
        private val QUAD_COORDS = floatArrayOf(
            -1.0f, -1.0f,   // bottom-left
            -1.0f, +1.0f,   // top-left
            +1.0f, -1.0f,   // bottom-right
            +1.0f, +1.0f,   // top-right
        )
    }

    var textureId: Int = -1
        private set

    private var program = 0
    private var positionAttrib = 0
    private var texCoordAttrib = 0
    private var textureUniform = 0
    private var redTintUniform = 0

    private lateinit var quadVertices: FloatBuffer
    private lateinit var quadTexCoords: FloatBuffer
    private lateinit var quadTexCoordsTransformed: FloatBuffer

    fun init(context: Context) {
        // Создаём OES текстуру для камеры
        val textures = IntArray(1)
        GLES30.glGenTextures(1, textures, 0)
        textureId = textures[0]

        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)

        // Компилируем шейдеры (GLES20-совместимые для OES)
        val vertSrc = ShaderUtil.loadShaderFromAssets(context, "background.vert")
        val fragSrc = ShaderUtil.loadShaderFromAssets(context, "background.frag")
        program = ShaderUtil.createProgram(vertSrc, fragSrc)

        positionAttrib = GLES30.glGetAttribLocation(program, "a_Position")
        texCoordAttrib = GLES30.glGetAttribLocation(program, "a_TexCoord")
        textureUniform = GLES30.glGetUniformLocation(program, "u_Texture")
        redTintUniform = GLES30.glGetUniformLocation(program, "u_RedTint")

        // Буфер вершин
        quadVertices = ByteBuffer.allocateDirect(QUAD_COORDS.size * FLOAT_SIZE)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        quadVertices.put(QUAD_COORDS)
        quadVertices.position(0)

        // Буфер текстурных координат (будет обновляться из ARCore)
        val defaultTexCoords = floatArrayOf(
            0.0f, 1.0f,
            0.0f, 0.0f,
            1.0f, 1.0f,
            1.0f, 0.0f,
        )
        quadTexCoords = ByteBuffer.allocateDirect(defaultTexCoords.size * FLOAT_SIZE)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        quadTexCoords.put(defaultTexCoords)
        quadTexCoords.position(0)

        quadTexCoordsTransformed = ByteBuffer.allocateDirect(defaultTexCoords.size * FLOAT_SIZE)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()

        ShaderUtil.checkGlError(TAG, "init")
    }

    fun draw(frame: Frame, redTintEnabled: Boolean) {
        if (frame.hasDisplayGeometryChanged()) {
            // Обновляем текстурные координаты с учётом поворота дисплея
            frame.transformCoordinates2d(
                Coordinates2d.VIEW_NORMALIZED,
                quadTexCoords,
                Coordinates2d.TEXTURE_NORMALIZED,
                quadTexCoordsTransformed
            )
        }

        // Без depth test для фона
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(false)

        GLES30.glUseProgram(program)

        // Биндим OES текстуру
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES30.glUniform1i(textureUniform, 0)

        // Красный оттенок
        GLES30.glUniform1f(redTintUniform, if (redTintEnabled) 1.0f else 0.0f)

        // Вершины
        GLES30.glEnableVertexAttribArray(positionAttrib)
        quadVertices.position(0)
        GLES30.glVertexAttribPointer(positionAttrib, COORDS_PER_VERTEX, GLES30.GL_FLOAT, false, 0, quadVertices)

        // Текстурные координаты
        GLES30.glEnableVertexAttribArray(texCoordAttrib)
        quadTexCoordsTransformed.position(0)
        GLES30.glVertexAttribPointer(texCoordAttrib, TEXCOORDS_PER_VERTEX, GLES30.GL_FLOAT, false, 0, quadTexCoordsTransformed)

        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

        GLES30.glDisableVertexAttribArray(positionAttrib)
        GLES30.glDisableVertexAttribArray(texCoordAttrib)

        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)

        ShaderUtil.checkGlError(TAG, "draw")
    }
}
