#version 300 es
// hud.vert — Вершинный шейдер HUD-элементов (screen-space)

precision highp float;

in vec2 a_Position;
uniform mat4 u_ProjMatrix;

void main() {
    gl_Position = u_ProjMatrix * vec4(a_Position, 0.0, 1.0);
}
