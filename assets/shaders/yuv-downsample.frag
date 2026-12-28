#version 330 core

in vec2 tex_coord;

uniform sampler2D texU;
uniform sampler2D texV;

layout(location = 0) out vec2 outUV;

void main() {
    outUV = vec2(texture(texU, tex_coord).r, texture(texV, tex_coord).r);
}
