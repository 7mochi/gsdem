#version 150

in vec2 v_uv;
in vec2 v_lightmapUv;
flat in float v_styleStep;
flat in vec4 v_styles;
flat in float v_flags;
in vec3 v_world;

uniform sampler2D u_texture;
uniform sampler2D u_lightmap;
uniform float u_lightStyles[65];
uniform float u_time;
uniform vec4 u_gamma;
uniform vec4 u_lightParams;
uniform int u_lightCount;
uniform vec4 u_lights[64];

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

vec3 lightmapLight(vec3 light) {
    vec3 index = min(light * 1020.0 * u_lightParams.y, vec3(1023.0));
    return lightTable(index / 1023.0) * u_lightParams.z;
}

vec3 dynamicLight(vec3 world, vec3 normal) {
    vec3 sum = vec3(0.0);
    for (int k = 0; k < 32; k++) {
        if (k >= u_lightCount) break;
        vec4 at = u_lights[2 * k];
        vec3 d = world - at.xyz;
        float off = dot(d, normal);
        float across = length(d - normal * off);
        float left = at.w - abs(off) - across;
        if (left > 0.0) {
            sum += u_lights[2 * k + 1].rgb * left / 255.0;
        }
    }
    return sum;
}

void main() {
    vec2 uv = v_uv;
    if (v_flags > 0.5 && v_flags < 1.5) {
        uv = vec2(
            v_uv.x + 8.0 * sin(v_uv.y * 0.125 + u_time),
            v_uv.y + 8.0 * sin(v_uv.x * 0.125 + u_time)
        ) / 64.0;
    }

    vec4 albedo = texture(u_texture, uv);
    if (albedo.a < 0.5) {
        discard;
    }

    vec3 light = vec3(0.0);
    float s0 = v_styles.x;
    if (s0 < 254.5) {
        light += texture(u_lightmap, v_lightmapUv).rgb * u_lightStyles[int(s0)];
    }
    float s1 = v_styles.y;
    if (s1 < 254.5) {
        light += texture(u_lightmap, v_lightmapUv + vec2(v_styleStep, 0.0)).rgb *
            u_lightStyles[int(s1)];
    }
    float s2 = v_styles.z;
    if (s2 < 254.5) {
        light += texture(u_lightmap, v_lightmapUv + vec2(v_styleStep * 2.0, 0.0)).rgb *
            u_lightStyles[int(s2)];
    }
    float s3 = v_styles.w;
    if (s3 < 254.5) {
        light += texture(u_lightmap, v_lightmapUv + vec2(v_styleStep * 3.0, 0.0)).rgb *
            u_lightStyles[int(s3)];
    }

    vec3 lit = min(
        texGamma(albedo.rgb) * lightmapLight(light + dynamicLight(
            v_world,
            normalize(cross(dFdx(v_world), dFdy(v_world)))
        )),
        vec3(1.0)
    );
    fragColor = vec4(lit, 1.0);
}
