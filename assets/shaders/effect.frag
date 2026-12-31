#version 150

in vec2 v_uv;
in vec4 v_color;

uniform sampler2D u_texture;

out vec4 fragColor;

void main() {
    vec4 texel = texture(u_texture, v_uv);
    fragColor = vec4(texel.rgb * v_color.rgb, texel.a * v_color.a);
}
