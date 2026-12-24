#ifdef GL_ES
precision mediump float;
#endif

uniform sampler2D u_diffuseTexture;
uniform sampler2D u_lightmapTexture;

varying vec2 v_diffuseUv;
varying vec2 v_lightmapUv;

void main() {
    vec4 albedo = texture2D(u_diffuseTexture, v_diffuseUv);
    if (albedo.a < 0.5) discard;
    vec3 light = texture2D(u_lightmapTexture, v_lightmapUv).rgb;
    gl_FragColor = vec4(albedo.rgb * light, 1.0);
}
