#version 150

// The air of a planet seen from outside: clouds (turning slowly over the ground) and the blue of the sky laid over
// the day side, thickest towards the rim, where it shows as a glowing edge past the ground; the twilight line
// warm. All in body directions (from the planet's centre).
uniform vec3 SunDir;
// the camera in body blocks
uniform vec3 CamBody;
uniform float Ground;
uniform float Shell;
// the sky's colour, how dense the air (1: the Overworld's), how cloudy
uniform vec3 AirColor;
uniform float AirDensity;
uniform float Clouds;
// the cloud map (CloudMap: as the planet's map, longitude and latitude) and how far its clouds have drifted (in u)
uniform sampler2D Coverage;
uniform float Drift;

in vec3 bodyPos;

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
    for (int i = 0; i < 6; i++) {
        v += a * noise(p);
        p = p * 2.03 + vec3(1.7, 9.2, 3.1);
        a *= 0.5;
    }
    return v;
}

void main() {
    vec3 n = normalize(bodyPos);
    vec3 toCam = CamBody - bodyPos;
    float dist = length(toCam);
    vec3 v = toCam / dist;
    if (dot(n, v) < 0.0) discard; // the far half of the shell: its near half is enough
    // how far the eye ray runs through the shell here: long at the rim, short straight down; past the ground's
    // rim the ray misses the planet and goes through the shell twice over
    float mu = dot(n, v);
    float h = Shell - Ground;
    float path = clamp(h / max(abs(mu), 0.02) / (h * 12.0), 0.0, 1.0);
    // the closest the eye ray comes to the centre: under Ground the ground is behind this point of the shell
    float b = length(cross(v, bodyPos));
    float limb = step(Ground, b) * step(0.0, mu); // 1: past the ground's rim

    float sunH = dot(n, SunDir);
    float day = smoothstep(-0.18, 0.25, sunH);
    float twilight = exp(-sunH * sunH * 40.0);

    // clouds: the cloud map (the same the clouds on the planet are made of, clouds.fsh), a little finer detail
    float lon = atan(-n.z, n.x), lat = asin(clamp(n.y, -1.0, 1.0));
    vec2 uv = vec2(lon / 6.2831853 - Drift, 0.5 - lat / 3.1415927);
    // the map says how likely, the detail where: separate clouds, merging where it is cloudy (as clouds.fsh)
    float cover = texture(Coverage, uv).r * Clouds;
    float thr = mix(0.70, 0.40, clamp(cover, 0.0, 1.0));
    float cloud = smoothstep(thr, thr + 0.1, fbm(n * 150.0)) * step(0.001, Clouds);
    // and darker at night: unlit clouds hardly show on the night side
    cloud *= smoothstep(-0.25, 0.1, sunH) * 0.9 + 0.1;
    cloud *= 1.0 - limb; // the shell's far side past the rim: only air there
    vec3 cloudLit = vec3(1.0) * (0.06 + 0.94 * max(sunH, 0.0)) + vec3(1.0, 0.55, 0.3) * twilight * 0.35;

    // the air: sky blue on the day side, deepening towards the rim; warm at the twilight line
    float rim = mix(path, pow(clamp(1.0 - (b - Ground) / (Shell - Ground), 0.0, 1.0), 1.5), limb);
    vec3 air = AirColor * day + vec3(1.0, 0.45, 0.2) * twilight * 0.6;
    float airA = AirDensity * clamp(rim * mix(0.85, 1.1, limb) + 0.12 * (1.0 - limb), 0.0, 1.0) * max(day, twilight * 0.6);

    vec3 col = mix(air, cloudLit, cloud);
    float a = clamp(airA + cloud * 0.95 * (1.0 - airA * 0.3), 0.0, 1.0);
    fragColor = vec4(col, a);
}
