package com.retail.shelf.data.ar

import android.content.Context
import android.opengl.GLES20
import android.opengl.GLES30
import android.util.Log

/**
 * Утилиты для компиляции и линковки OpenGL ES шейдеров.
 */
object ShaderUtil {

    private const val TAG = "ShaderUtil"

    /**
     * Загружает GLSL исходник из assets/shaders/.
     */
    fun loadShaderFromAssets(context: Context, fileName: String): String {
        return context.assets.open("shaders/$fileName").bufferedReader().readText()
    }

    /**
     * Компилирует шейдер указанного типа.
     * @param type GLES30.GL_VERTEX_SHADER или GLES30.GL_FRAGMENT_SHADER
     * @param source GLSL исходный код
     * @return ID скомпилированного шейдера, или 0 при ошибке
     */
    fun compileShader(type: Int, source: String): Int {
        val shader = GLES30.glCreateShader(type)
        if (shader == 0) {
            Log.e(TAG, "glCreateShader failed for type $type")
            return 0
        }
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)

        val compiled = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            val infoLog = GLES30.glGetShaderInfoLog(shader)
            Log.e(TAG, "Shader compilation failed: $infoLog")
            GLES30.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    /**
     * Линкует программу из vertex и fragment шейдеров.
     * @return ID программы, или 0 при ошибке
     */
    fun createProgram(vertexShaderSrc: String, fragmentShaderSrc: String): Int {
        val vertexShader = compileShader(GLES30.GL_VERTEX_SHADER, vertexShaderSrc)
        if (vertexShader == 0) return 0

        val fragmentShader = compileShader(GLES30.GL_FRAGMENT_SHADER, fragmentShaderSrc)
        if (fragmentShader == 0) {
            GLES30.glDeleteShader(vertexShader)
            return 0
        }

        val program = GLES30.glCreateProgram()
        if (program == 0) {
            Log.e(TAG, "glCreateProgram failed")
            return 0
        }

        GLES30.glAttachShader(program, vertexShader)
        GLES30.glAttachShader(program, fragmentShader)
        GLES30.glLinkProgram(program)

        val linked = IntArray(1)
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, linked, 0)
        if (linked[0] == 0) {
            val infoLog = GLES30.glGetProgramInfoLog(program)
            Log.e(TAG, "Program linking failed: $infoLog")
            GLES30.glDeleteProgram(program)
            GLES30.glDeleteShader(vertexShader)
            GLES30.glDeleteShader(fragmentShader)
            return 0
        }

        // Шейдеры можно удалить после линковки — они уже привязаны к программе
        GLES30.glDeleteShader(vertexShader)
        GLES30.glDeleteShader(fragmentShader)

        return program
    }

    /**
     * Проверяет GL ошибки и логирует их.
     */
    fun checkGlError(tag: String, operation: String) {
        var error: Int
        while (GLES30.glGetError().also { error = it } != GLES30.GL_NO_ERROR) {
            Log.e(tag, "$operation: glError 0x${Integer.toHexString(error)}")
        }
    }
}
