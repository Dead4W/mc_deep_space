#version 150
in vec3 ray;
uniform vec3 SunDir;
uniform vec3 Pole;
uniform vec3 Centre;
// Earth air column, clear weather, star visibility, solar visibility
uniform vec4 Conditions;
out vec4 fragColor;

float hash(vec3 p) {
    p = fract(p * 0.3183099 + vec3(0.11, 0.17, 0.13));
    p *= 17.0;
    return fract(p.x * p.y * p.z * (p.x + p.y + p.z));
}

float noise(vec3 x) {
    vec3 i = floor(x), f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(mix(hash(i), hash(i + vec3(1, 0, 0)), f.x), mix(hash(i + vec3(0, 1, 0)), hash(i + vec3(1, 1, 0)), f.x), f.y),
               mix(mix(hash(i + vec3(0, 0, 1)), hash(i + vec3(1, 0, 1)), f.x), mix(hash(i + vec3(0, 1, 1)), hash(i + vec3(1, 1, 1)), f.x), f.y), f.z);
}

float fbm(vec3 p) {
    float v = 0.0, a = 0.5;
    for (int i = 0; i < 4; i++) {
        v += a * noise(p);
        p = p * 2.03 + vec3(1.7, 9.2, 3.1);
        a *= 0.5;
    }
    return v;
}

void main() {
    vec3 d = normalize(ray);
    float h = max(d.y, 0.0);
    float mu = max(dot(d, SunDir), 0.0);
    float day = smoothstep(-0.19, 0.3, SunDir.y) * Conditions.w;
    float dusk = exp(-42.0 * SunDir.y * SunDir.y) * Conditions.w;
    float path = exp(-3.8 * h);
    vec3 sky = mix(vec3(0.025,0.047,0.11), vec3(0.095,0.32,0.67), day);
    sky += path * mix(vec3(0.052,0.058,0.09), vec3(0.62,0.54,0.31), day);
    sky += vec3(1.0,0.84,0.58) * day * pow(mu, 9.0) * 0.24;
    float scatter = dusk * exp(-3.2 * h) * (0.32 + 0.68 * mu * mu);
    sky = mix(sky, vec3(1.0,0.35,0.12), scatter);
    sky += vec3(0.52,0.18,0.055) * dusk * pow(mu, 12.0);
    float air = Conditions.x * Conditions.y * smoothstep(0.0,0.12,h);
    float stars = Conditions.z * mix(1.0, 0.36 * smoothstep(0.0,0.35,h), Conditions.x);
    vec3 galaxy = vec3(0.0);
    float b = dot(d, Pole);
    if (stars > 0.001 && abs(b) < 0.6) {
        // Noise in fixed celestial coordinates keeps the dust lanes attached to the star field.
        vec3 p = vec3(dot(d,Centre), b, dot(d,cross(Pole,Centre)));
        float bulge = pow(max(p.x, 0.0), 6.0);
        float dust = fbm(p * 13.0);
        float lane = (b + 0.14 * (dust - 0.46)) / (0.13 + bulge * 0.09);
        float band = exp(-lane * lane) * smoothstep(0.15,0.8,fbm(p * 30.0));
        band *= 1.0 - 0.88 * exp(-lane * lane * 18.0) * smoothstep(0.28,0.6,dust);
        galaxy = mix(vec3(0.10,0.14,0.22),vec3(0.36,0.27,0.21),bulge) * band * stars;
    }
    float grain = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056,0.00583715))));
    fragColor = vec4((sky + (grain - 0.5) / 255.0) * air + galaxy, air);
}
