#version 150

in vec3 a_position;
in vec2 a_uv;

uniform mat4 u_viewProjection;

out vec2 v_uv;

void main() {
    vec4 clip = u_viewProjection * vec4(a_position, 0.0);
    gl_Position = vec4(clip.xy, clip.w, clip.w);
    v_uv = a_uv;
}
