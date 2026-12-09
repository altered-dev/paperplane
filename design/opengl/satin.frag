precision mediump float;
varying mediump vec2 uv;
uniform float aspect;
uniform vec2 phase;

void main() {
    vec2 p = (uv - vec2(0.79, 0.51)) * vec2(aspect, 1.0);
    p = mat2(0.94, -0.34, 0.34, 0.94) * p;
    vec2 oval = p * vec2(0.90, 1.38);
    float radius = length(oval);
    float band = (radius - 0.38) / 0.105;
    vec3 ground = mix(vec3(0.052, 0.065, 0.071), vec3(0.093, 0.108, 0.114), uv.y);
    float cover = 1.0 - smoothstep(0.96, 1.0, abs(band));
    vec2 direction = oval / max(radius, 0.001);
    float crown = sqrt(max(0.0, 1.0 - band * band));
    float brush = 0.008 * cos(radius * 1400.0);
    float reflection = 0.22 + 0.28 * crown + 0.21 * direction.y;
    float movingGlint = pow(max(dot(direction, phase), 0.0), 24.0);
    reflection += 0.48 * movingGlint * crown + brush;
    vec3 color = mix(ground, vec3(0.89, 0.96, 0.95) * reflection, cover);
    vec2 drop = (p - vec2(-0.32, -0.15)) / vec2(0.12, 0.15);
    float distance = length(drop);
    float body = 1.0 - smoothstep(0.97, 1.0, distance);
    float rim = smoothstep(0.57, 0.96, distance);
    float glint = pow(max(0.0, 1.0 - length(drop - vec2(-0.46, 0.37))), 9.0);
    vec3 glass = mix(color * vec3(0.56, 0.99, 0.87), vec3(0.36, 0.87, 0.73), rim);
    glass += vec3(0.64, 0.78, 0.74) * glint * (0.60 + 0.40 * phase.y);
    gl_FragColor = vec4(mix(color, glass, body), 1.0);
}
