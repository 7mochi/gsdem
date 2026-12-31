#version 150

in vec2 v_uv;

uniform sampler2D u_texture;

out vec4 fragColor;

void main() {
    fragColor = vec4(texture(u_texture, v_uv).rgb, 1.0);
}
