attribute vec3 a_position;
attribute vec2 a_texCoord0;
attribute vec2 a_texCoord1;

uniform mat4 u_projViewTrans;

varying vec2 v_diffuseUv;
varying vec2 v_lightmapUv;

void main() {
    v_diffuseUv = a_texCoord0;
    v_lightmapUv = a_texCoord1;
    gl_Position = u_projViewTrans * vec4(a_position, 1.0);
}
