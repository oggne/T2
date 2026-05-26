#version 300 es
// box.vert — Вершинный шейдер каркасного бокса (BoundingBox)

precision highp float;

in vec3 a_Position;
uniform mat4 u_MVPMatrix;

void main() {
    gl_Position = u_MVPMatrix * vec4(a_Position, 1.0);
}
