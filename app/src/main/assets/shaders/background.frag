// background.frag — Фрагментный шейдер камеры ARCore
// Красный оттенок "Терминатор" управляется uniform u_RedTint

#extension GL_OES_EGL_image_external : require

precision mediump float;

varying vec2 v_TexCoord;
uniform samplerExternalOES u_Texture;
uniform float u_RedTint;

void main() {
    vec4 color = texture2D(u_Texture, v_TexCoord);

    // Применяем красный оттенок: усиливаем R, ослабляем G и B
    color.r = mix(color.r, min(color.r * 1.3, 1.0), u_RedTint);
    color.g = mix(color.g, color.g * 0.7, u_RedTint);
    color.b = mix(color.b, color.b * 0.7, u_RedTint);

    gl_FragColor = color;
}
