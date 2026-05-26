package com.retail.shelf.data.ar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.opengl.GLES30
import android.opengl.Matrix
import android.util.LruCache
import com.google.ar.core.Pose
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Рендерит текстовые метки как billboard-квады (всегда повёрнуты к камере).
 * Текст рисуется через Android Canvas → Bitmap → GL-текстура.
 */
class LabelRenderer {

    companion object {
        private const val TAG = "LabelRenderer"
        private const val FLOAT_SIZE = 4
        private const val LABEL_HEIGHT_METERS = 0.04f  // Высота метки в метрах
        private const val CHAR_WIDTH_METERS = 0.018f    // Ширина одного символа в метрах
        private const val BITMAP_HEIGHT = 64
        private const val TEXT_SIZE = 48f
        private const val MAX_CACHED_TEXTURES = 30
    }

    private var program = 0
    private var positionAttrib = 0
    private var texCoordAttrib = 0
    private var mvpMatrixUniform = 0
    private var textureUniform = 0

    // Кеш текстур по строке текста
    private val textureCache = LruCache<String, Int>(MAX_CACHED_TEXTURES)

    // Quad вершины (будут пересчитаны для каждой метки)
    private val quadVertices = FloatBuffer.allocate(12) // 4 вершины × 3 координаты
    private val quadTexCoords: FloatBuffer

    private val paint = Paint().apply {
        color = Color.WHITE
        textSize = TEXT_SIZE
        typeface = Typeface.MONOSPACE
        isAntiAlias = true
        isFakeBoldText = true
    }

    private val bgPaint = Paint().apply {
        color = 0xCC000000.toInt()  // Полупрозрачный чёрный фон
        style = Paint.Style.FILL
    }

    init {
        val texCoords = floatArrayOf(
            0.0f, 1.0f,  // bottom-left
            0.0f, 0.0f,  // top-left
            1.0f, 1.0f,  // bottom-right
            1.0f, 0.0f,  // top-right
        )
        quadTexCoords = ByteBuffer.allocateDirect(texCoords.size * FLOAT_SIZE)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        quadTexCoords.put(texCoords)
        quadTexCoords.position(0)
    }

    fun init(context: Context) {
        val vertSrc = ShaderUtil.loadShaderFromAssets(context, "label.vert")
        val fragSrc = ShaderUtil.loadShaderFromAssets(context, "label.frag")
        program = ShaderUtil.createProgram(vertSrc, fragSrc)

        positionAttrib = GLES30.glGetAttribLocation(program, "a_Position")
        texCoordAttrib = GLES30.glGetAttribLocation(program, "a_TexCoord")
        mvpMatrixUniform = GLES30.glGetUniformLocation(program, "u_MVPMatrix")
        textureUniform = GLES30.glGetUniformLocation(program, "u_Texture")

        ShaderUtil.checkGlError(TAG, "init")
    }

    /**
     * Рисует текстовую метку как billboard над указанным якорем.
     * @param viewMatrix матрица вида камеры
     * @param projMatrix матрица проекции
     * @param anchorPose позиция якоря
     * @param text текст метки
     * @param yOffset смещение вверх от якоря (метры)
     */
    fun draw(
        viewMatrix: FloatArray,
        projMatrix: FloatArray,
        anchorPose: Pose,
        text: String,
        yOffset: Float = 0.12f,
    ) {
        if (text.isEmpty()) return

        val textureId = getOrCreateTexture(text)
        if (textureId == 0) return

        // Вычисляем размер квада в мировых координатах
        val labelWidth = text.length * CHAR_WIDTH_METERS
        val labelHeight = LABEL_HEIGHT_METERS
        val halfW = labelWidth / 2f
        val halfH = labelHeight / 2f

        // Billboard: извлекаем right и up вектора из view matrix
        val rightX = viewMatrix[0]
        val rightY = viewMatrix[4]
        val rightZ = viewMatrix[8]
        val upX = viewMatrix[1]
        val upY = viewMatrix[5]
        val upZ = viewMatrix[9]

        // Центр метки — позиция якоря + смещение вверх
        val cx = anchorPose.tx()
        val cy = anchorPose.ty() + yOffset
        val cz = anchorPose.tz()

        // 4 вершины billboard-квада
        val vertices = floatArrayOf(
            // bottom-left
            cx - rightX * halfW - upX * halfH,
            cy - rightY * halfW - upY * halfH,
            cz - rightZ * halfW - upZ * halfH,
            // top-left
            cx - rightX * halfW + upX * halfH,
            cy - rightY * halfW + upY * halfH,
            cz - rightZ * halfW + upZ * halfH,
            // bottom-right
            cx + rightX * halfW - upX * halfH,
            cy + rightY * halfW - upY * halfH,
            cz + rightZ * halfW - upZ * halfH,
            // top-right
            cx + rightX * halfW + upX * halfH,
            cy + rightY * halfW + upY * halfH,
            cz + rightZ * halfW + upZ * halfH,
        )

        val vertBuf = ByteBuffer.allocateDirect(vertices.size * FLOAT_SIZE)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        vertBuf.put(vertices)
        vertBuf.position(0)

        // MVP = Proj × View (модель уже встроена в вершины)
        val vpMatrix = FloatArray(16)
        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        GLES30.glUseProgram(program)

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)

        GLES30.glUniformMatrix4fv(mvpMatrixUniform, 1, false, vpMatrix, 0)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureId)
        GLES30.glUniform1i(textureUniform, 0)

        GLES30.glEnableVertexAttribArray(positionAttrib)
        GLES30.glVertexAttribPointer(positionAttrib, 3, GLES30.GL_FLOAT, false, 0, vertBuf)

        GLES30.glEnableVertexAttribArray(texCoordAttrib)
        quadTexCoords.position(0)
        GLES30.glVertexAttribPointer(texCoordAttrib, 2, GLES30.GL_FLOAT, false, 0, quadTexCoords)

        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

        GLES30.glDisableVertexAttribArray(positionAttrib)
        GLES30.glDisableVertexAttribArray(texCoordAttrib)
        GLES30.glDisable(GLES30.GL_BLEND)

        ShaderUtil.checkGlError(TAG, "draw")
    }

    private fun getOrCreateTexture(text: String): Int {
        textureCache.get(text)?.let { return it }

        // Рисуем текст в Bitmap
        val textWidth = paint.measureText(text).toInt() + 16 // padding
        val bitmapWidth = maxOf(textWidth, 32)
        val bitmap = Bitmap.createBitmap(bitmapWidth, BITMAP_HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // Фон
        canvas.drawRect(0f, 0f, bitmapWidth.toFloat(), BITMAP_HEIGHT.toFloat(), bgPaint)
        // Текст (вертикально центрирован)
        val textY = (BITMAP_HEIGHT / 2f) - ((paint.descent() + paint.ascent()) / 2f)
        canvas.drawText(text, 8f, textY, paint)

        // Загружаем в GL текстуру
        val texIds = IntArray(1)
        GLES30.glGenTextures(1, texIds, 0)
        val texId = texIds[0]

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        val buf = ByteBuffer.allocateDirect(bitmap.byteCount)
        bitmap.copyPixelsToBuffer(buf)
        buf.position(0)

        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA,
            bitmap.width, bitmap.height, 0,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf
        )

        bitmap.recycle()

        textureCache.put(text, texId)
        return texId
    }
}
