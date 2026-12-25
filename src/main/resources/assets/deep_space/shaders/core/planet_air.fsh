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

float fbm(vec3 p, float footprint) {
    float v = 0.0, a = 0.5;
    for (int i = 0; i < 6; i++) {
        // Blend subpixel octaves into their mean at the limb and on distant globes.
        v += a * mix(noise(p), 0.5, smoothstep(0.35, 1.1, footprint));
        footprint *= 2.03;
        p = p * 2.03 + vec3(1.7, 9.2, 3.1);
        a *= 0.5;
    }
    return v;
}

void main() {
    vec3 n = normalize(bodyPos);
    // Measure the footprint before any discard. Unit directions have no longitude seam.
    float pixel = max(length(dFdx(n)), length(dFdy(n)));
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
    // Filter the weather map even at the limb, without taking derivatives across the date line.
    float lod = log2(max(1.0, pixel * float(textureSize(Coverage, 0).x) / 6.2831853));
    float cover = textureLod(Coverage, uv, lod).r;
    // Advect the smaller cells with the same wind. The weather map already contains the fronts.
    float angle = Drift * 6.2831853;
    vec3 wind = n;
    wind.xz = mat2(cos(angle), sin(angle), -sin(angle), cos(angle)) * n.xz;
    // Shear cloud streets along parallels, with a broad displacement for curved fronts.
    // The underlying coverage map controls the clearings. Fine detail fades with distance.
    vec3 q = wind * vec3(12.0, 23.0, 12.0);
    float front = noise(wind * 5.0 + vec3(0.0, 2.3, 0.0)) - 0.5;
    q.y += 2.6 * front;
    float bands = fbm(q, pixel * 23.0);
    float cells = fbm(wind * 47.0 + vec3(1.4, 3.1, 0.0), pixel * 47.0);
    float field = 0.25 * cover + 0.49 * bands + 0.26 * cells;
    float thickness = smoothstep(0.44, 0.66, field);
    float veil = smoothstep(0.38, 0.57, field);
    float cloud = (0.18 * veil + 0.75 * thickness) * Clouds * (1.0 - limb);
    vec3 cloudLit = vec3(0.025,0.035,0.06) + mix(vec3(0.68,0.76,0.88), vec3(1.08), thickness)
                  * sqrt(max(sunH, 0.0)) + vec3(0.51,0.24,0.12) * twilight;

    float altitude = clamp((b - Ground) / h, 0.0, 1.0);
    float rim = mix(min(1.0, path + 0.52 * pow(max(0.0, 1.0 - mu), 4.0)), exp(-3.8 * altitude) * (1.0 - altitude), limb);
    vec3 air = AirColor * (0.65 + 0.6 * rim) * day + vec3(1.0,0.38,0.15) * twilight * 0.6;
    float airA = AirDensity * clamp(rim + 0.045 * (1.0 - limb), 0.0, 1.0) * max(day, twilight * 0.6);
    // Air lies in front of the clouds. Return straight alpha for the shell blend.
    float a = airA + cloud * (1.0 - airA);
    fragColor = vec4((air * airA + cloudLit * cloud * (1.0 - airA)) / max(a, 0.0001), a);
}
