#version 330 core

in vec2 tex_coord;

uniform sampler2D tex;

layout(location = 0) out float outY;
layout(location = 1) out float outU;
layout(location = 2) out float outV;

const mat4x3 rgbToYuvBT709TV = mat4x3(
    0.183302, -0.101039,  0.440938,
    0.616640, -0.339900, -0.400505,
    0.062250,  0.440938, -0.040431,
    0.062745,  0.501961,  0.501961
);

void main() {
    vec3 src = texture(tex, vec2(tex_coord.x, 1.0 - tex_coord.y)).rgb;
    vec3 color = rgbToYuvBT709TV * vec4(src, 1.0);
    outY = color.r;
    outU = color.g;
    outV = color.b;
}
