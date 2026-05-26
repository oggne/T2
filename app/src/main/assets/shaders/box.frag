#version 300 es
// box.frag — Фрагментный шейдер каркасного бокса

precision mediump float;

uniform vec4 u_Color;
out vec4 fragColor;

void main() {
    fragColor = u_Color;
}
