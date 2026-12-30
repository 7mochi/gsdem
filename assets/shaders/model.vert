#version 150

in vec3 a_position;
in vec2 a_uv;
in vec3 a_light;

uniform mat4 u_viewProjection;

out vec2 v_uv;
out vec3 v_light;

void main() {
    gl_Position = u_viewProjection * vec4(a_position, 1.0);
    v_uv = a_uv;
    v_light = a_light;
}
