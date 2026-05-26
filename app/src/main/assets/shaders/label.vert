#version 300 es
// label.vert — Вершинный шейдер текстовых меток (billboard)

precision highp float;

in vec3 a_Position;
in vec2 a_TexCoord;

uniform mat4 u_MVPMatrix;

out vec2 v_TexCoord;

void main() {
    v_TexCoord = a_TexCoord;
    gl_Position = u_MVPMatrix * vec4(a_Position, 1.0);
}
