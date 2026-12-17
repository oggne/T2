package com.retail.shelf.presentation.camera

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import com.retail.shelf.domain.manager.CameraFxMode

/**
 * Hardware GPU RenderEffect filters for Terminator optical vision modes (Phone mode).
 */
object TerminatorCameraFx {

    private const val SOBEL_CV_AGSL = """
        uniform shader inputShader;

        half4 main(float2 fragCoord) {
            half4 c = inputShader.eval(fragCoord);
            float lumC = dot(c.rgb, half3(0.299, 0.587, 0.114));

            float lumL = dot(inputShader.eval(fragCoord + float2(-2.0, 0.0)).rgb, half3(0.299, 0.587, 0.114));
            float lumR = dot(inputShader.eval(fragCoord + float2( 2.0, 0.0)).rgb, half3(0.299, 0.587, 0.114));
            float lumU = dot(inputShader.eval(fragCoord + float2( 0.0,-2.0)).rgb, half3(0.299, 0.587, 0.114));
            float lumD = dot(inputShader.eval(fragCoord + float2( 0.0, 2.0)).rgb, half3(0.299, 0.587, 0.114));

            float gx = abs(lumR - lumL);
            float gy = abs(lumD - lumU);
            float edge = clamp((gx + gy) * 3.1, 0.0, 1.0);

            float scanline = 0.88 + 0.12 * sin(fragCoord.y * 1.15);
            float baseRed = lumC * 0.42 * scanline;
            float r = clamp(baseRed + edge * 1.15, 0.0, 1.0);
            float g = clamp(edge * edge * 0.28, 0.0, 0.45);
            float b = clamp(edge * edge * 0.18, 0.0, 0.30);
            return half4(r, g, b, c.a);
        }
    """

    fun createCameraRenderEffect(mode: CameraFxMode): RenderEffect? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        if (mode == CameraFxMode.NORMAL) return null

        if (mode == CameraFxMode.CV_EDGES && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val shaderEffect = runCatching {
                val shader = RuntimeShader(SOBEL_CV_AGSL)
                RenderEffect.createRuntimeShaderEffect(shader, "inputShader")
            }.getOrNull()
            if (shaderEffect != null) return shaderEffect
        }

        val matrix = ColorMatrix(
            floatArrayOf(
                0.55f, 0.90f, 0.25f, 0f, -18f,
                0.08f, 0.12f, 0.04f, 0f, 0f,
                0.05f, 0.08f, 0.03f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
        return RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(matrix))
    }
}
