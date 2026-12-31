#version 150

in vec2 v_uv;
in vec3 v_light;

uniform sampler2D u_texture;
uniform vec4 u_gamma;
uniform vec4 u_lightParams;
uniform float u_alpha;

out vec4 fragColor;

vec3 texGamma(vec3 colour) {
    return pow(max(colour, vec3(0.0)), vec3(u_gamma.x));
}

vec3 lightTable(vec3 value) {
    vec3 f = pow(max(value, vec3(0.0)), vec3(u_gamma.y));
    if (u_lightParams.x > 1.0) {
        f = f * u_lightParams.x;
    }
    float knee = u_gamma.w;
    vec3 low = f / knee * 0.125;
    vec3 high = (f - knee) / (1.0 - knee) * 0.875 + 0.125;
    f = mix(high, low, step(f, vec3(knee)));
    return pow(max(f, vec3(0.0)), vec3(u_gamma.z));
}

vec3 modelLight(vec3 light) {
    return lightTable(clamp(light, vec3(0.0), vec3(1.0)) * (1020.0 / 1023.0));
}

void main() {
    vec4 albedo = texture(u_texture, v_uv);
    if (albedo.a < 0.5) {
        discard;
    }
    vec3 light = v_light;
    fragColor = vec4(min(texGamma(albedo.rgb) * modelLight(light), vec3(1.0)), u_alpha);
}
