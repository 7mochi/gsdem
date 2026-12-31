#version 150

in vec3 a_position;
in vec2 a_uv;
in vec2 a_lightmapUv;
in float a_styleStep;
in vec4 a_styles;
in float a_flags;

uniform mat4 u_viewProjection;
uniform mat4 u_model;

out vec2 v_uv;
out vec2 v_lightmapUv;
flat out float v_styleStep;
flat out vec4 v_styles;
flat out float v_flags;
out vec3 v_world;

void main() {
    vec4 world = u_model * vec4(a_position, 1.0);
    gl_Position = u_viewProjection * world;
    v_world = world.xyz;
    v_uv = a_uv;
    v_lightmapUv = a_lightmapUv;
    v_styleStep = a_styleStep;
    v_styles = a_styles;
    v_flags = a_flags;
}
