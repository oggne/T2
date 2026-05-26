#version 300 es
// label.frag — Фрагментный шейдер текстовых меток

precision mediump float;

in vec2 v_TexCoord;
uniform sampler2D u_Texture;

out vec4 fragColor;

void main() {
    vec4 texColor = texture(u_Texture, v_TexCoord);
    if (texColor.a < 0.01) discard;
    fragColor = texColor;
}
