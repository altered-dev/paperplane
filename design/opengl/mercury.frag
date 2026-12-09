precision mediump float;
varying mediump vec2 uv;
uniform float aspect;
uniform vec2 phase;

void main() {
    vec2 p = (uv - vec2(0.74, 0.52)) * vec2(aspect, 1.0);
    p = mat2(0.92, -0.39, 0.39, 0.92) * p;
    float shift = (1.0 + phase.x) * 0.022;
    vec2 a = (p + vec2(0.22 + shift, 0.08)) * vec2(0.95, 1.04);
    vec2 b = (p - vec2(0.20 + shift, 0.10)) * vec2(0.90, 1.10);
    float ra = length(a);
    float rb = length(b);
    float da = ra - 0.205;
    float db = rb - 0.225;
    float h = clamp(0.5 + 0.5 * (db - da) / 0.10, 0.0, 1.0);
    float d = mix(db, da, h) - 0.10 * h * (1.0 - h);
    vec2 radial = mix(b / max(rb, 0.001), a / max(ra, 0.001), h);
    float depth = clamp(-d / 0.20, 0.0, 1.0);
    vec3 normal = normalize(vec3(radial * (1.0 - depth), sqrt(depth)));
    float studio = dot(normal, vec3(-0.42, 0.76, 0.49));
    float strip = 1.0 - smoothstep(0.015, 0.17, abs(studio - 0.57));
    float rim = 1.0 - smoothstep(0.0, 0.06, -d);
    vec3 nickel = vec3(0.095, 0.119, 0.135) + 0.28 * max(0.0, studio);
    nickel += vec3(0.62, 0.72, 0.70) * strip + vec3(0.10, 0.41, 0.33) * rim;
    vec3 ground = vec3(0.054, 0.065, 0.074) + 0.015 * uv.y;
    float throat = 1.0 - smoothstep(0.0, 0.05, length(p * vec2(0.85, 1.6)));
    ground += vec3(0.04, 0.47, 0.38) * throat;
    gl_FragColor = vec4(mix(nickel, ground, smoothstep(-0.002, 0.002, d)), 1.0);
}
