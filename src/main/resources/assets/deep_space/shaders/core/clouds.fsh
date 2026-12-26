#version 150

// The clouds over the planet one stands on, at their height over the curved ground (map blocks, from the camera):
// cumulus heaps with flat bases, marched through with the sun's light wherever they are seen, the steps growing with
// the distance (fine near, a few far). Where they are: the cloud map (CloudMap: the weather, how likely clouds are)
// over the baked shapes (Shapes: cells of Perlin-Worley noise). Near the camera, high up, finer billows, and holes
// where things are and wakes where they went (Holes).
uniform sampler2D Coverage;
uniform sampler2D Shapes;
// the world's depth (full resolution; the clouds are drawn at half)
uniform sampler2D SceneDepth;
uniform sampler2D PlanetDepth;
uniform mat4 PlanetInvViewProj;
uniform int UsePlanetDepth;
uniform sampler2D DhDepth;
uniform mat4 DhInvViewProj;
uniform vec2 DhDepthParams;

// clip space -> camera-relative world (the camera's turn only)
uniform mat4 InvViewProj;
// the camera's height over sea level, the sea's radius, the circumference (map blocks)
uniform float CamAlt;
uniform float Radius;
uniform float Circ;
// the camera's map x, z (the wind's drift taken off x), and the same within the shapes' period
uniform vec2 CamMap;
uniform vec2 NoiseOrigin;
// the same two for the map as it was before the camera came over a pole, turned half round; how much of its clouds is left
uniform vec4 TurnedMap;
uniform float Turned;
// the layer: its middle, the bases, the tallest tops (heights over sea level)
uniform vec3 Layer;
// x: how near the camera is to the layer (0..1: the fine detail, the holes), y: how cloudy the planet (1: the
// Overworld), z: seconds
uniform vec3 Mode;
uniform vec3 SunDir;
uniform int HoleCount;
// things in the clouds and where they went: camera-relative map position, radius
uniform vec4 Holes[24];

in vec2 ndc;

out vec4 fragColor;

// the shapes' period (CloudMap.PERIOD) and texels
const float PERIOD = 16384.0;
const float TEXEL = 16.0;
// ... fitted to the circumference, so that the shapes meet where the map does
float period = Circ / max(round(Circ / PERIOD), 1.0);
// the map now looked at
vec2 camMap = CamMap;
vec2 noiseOrigin = NoiseOrigin;
// how far the clouds are seen; how far the fine detail reaches
const float FAR = 150000.0;
const float NEAR = 4000.0;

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

// where a point is on the map: (x offset, height over sea level, z offset) from the camera, along the curved ground
vec3 toMap(vec3 p) {
    vec3 c = vec3(0.0, -(Radius + CamAlt), 0.0);
    vec3 rel = p - c;
    float r = length(rel);
    float h = length(rel.xz);
    float arc = atan(h, rel.y) * Radius;
    vec2 off = h > 1e-3 ? rel.xz / h * arc : vec2(0.0);
    return vec3(off.x, r - Radius, off.y);
}

vec2 cell(vec3 m) {
    vec2 uv = vec2((camMap.x + m.x) / Circ, 0.5 + (camMap.y + m.z) / (Circ * 0.5));
    return textureLod(Coverage, uv, 0.0).rg;
}

// the cover: above it, a cloud. Cloudy weather: many, merging; fair: a few small ones
float threshold(float cover) {
    return mix(0.72, 0.42, clamp(cover, 0.0, 1.0));
}

// the cloud field at a map point: x the cells, y the puffs (for the edges), z where clouds tower. Two samples of the
// cells, one turned and larger, so the repeat does not show
vec3 field(vec2 xz, float lod) {
    // Integer turns over the full map keep the secondary field continuous when wind
    // crosses the longitude seam. Its broader cells also break up the repeating towers.
    vec2 cycles = round(vec2(0.344, 0.258) * (Circ / period));
    vec2 uv2 = mat2(cycles.x, -cycles.y, cycles.y, cycles.x) * ((camMap + xz) / Circ);
    vec2 b = textureLod(Shapes, uv2 + vec2(0.37, 0.71), max(lod - 1.2, 0.0)).rb;
    vec2 uv = (noiseOrigin + xz) / period;
    vec3 a = textureLod(Shapes, uv + (b.y - 0.5) * vec2(0.10, 0.055), lod).rgb;
    return vec3((mix(a.r, b.x, 0.39) - 0.5) * 1.36 + 0.5, a.g, mix(a.b, b.y, 0.65));
}

float cloud(vec3 m, float step, float dist) {
    float h = (m.y - Layer.y) / (Layer.z - Layer.y);
    if (h < 0.0 || h > 1.0) return 0.0;
    vec2 c = cell(m);
    float cover = c.r * Mode.y;
    float lod = clamp(log2(step / TEXEL), 0.0, 7.0);
    // the puffs lean with the height (the wind shears them)
    vec3 f = field(m.xz + vec2(h * 300.0, h * 120.0), lod);
    // far off the small clouds go (the threshold rises): thinner
    float far = smoothstep(8000.0, 90000.0, dist);
    float over = f.x - threshold(cover) - 0.04 * far;
    if (over <= 0.0) return 0.0;
    // each cloud its own height: most are low heaps (a few hundred blocks), where the towers field is high they grow
    // into towers through the whole layer, more so in the tropics and in cloudy weather; the bigger the cloud, the
    // taller. The bases sit a little lower under the towers (they draw air up)
    float tower = smoothstep(0.5, 0.8, f.z);
    tower *= tower;
    // the height grows towards the cloud's core (how far over the threshold), so a cloud is a mound: thin at its
    // edges, a tower only out of its middle
    float core = smoothstep(0.0, 0.32, over);
    float tall = (0.18 + 0.69 * tower * (0.45 + 0.55 * c.g)) * (0.32 + 0.68 * core);
    float base = 0.06 * (1.0 - tower) + 0.015;
    float hb = h - base;
    if (hb < 0.0) return 0.0;
    float hn = hb / tall;
    if (hn >= 1.0) return 0.0;
    // the puffs change with the height (two samples drifting apart as it rises), so the sides are lumpy, not
    // streaked straight up
    vec2 uv = (noiseOrigin + m.xz) / period;
    float plod = max(lod - 1.0, 0.0);
    float puff = 0.5 * textureLod(Shapes, uv + m.y * vec2(0.9, 0.4) / period, plod).g
               + 0.5 * textureLod(Shapes, (camMap + m.xz) * (round(1.7 * Circ / period) / Circ) + m.y * vec2(-0.5, 0.85) / period, plod).g;
    // a rounded top
    float shape = over - 0.14 * hn * hn - 0.015;
    // the edges break up in puffs, more so high up (cauliflower tops)
    float edge = (1.0 - puff) * (0.04 + 0.06 * hn);
    if (Mode.x > 0.0 && dist < NEAR) {
        vec3 q = vec3(camMap.x + m.x, m.y, camMap.y + m.z) / 140.0 + vec3(0.0, Mode.z * 0.01, 0.0);
        edge += (noise(q) * 0.6 + noise(q * 2.7) * 0.4 - 0.5) * 0.05 * Mode.x * (1.0 - dist / NEAR);
    }
    return clamp((shape - edge) * 5.0, 0.0, 1.0) * smoothstep(0.0, 0.025, hb) * (1.0 - smoothstep(0.68, 1.0, hn));
}

// the clouds' density at a map point; step: the march's step there (how much detail it can see)
float density(vec3 m, float step, float dist) {
    float dens = Turned < 1.0 ? cloud(m, step, dist) : 0.0;
    if (Turned > 0.0) {
        camMap = TurnedMap.xy;
        noiseOrigin = TurnedMap.zw;
        dens = mix(dens, cloud(vec3(-m.x, m.y, -m.z), step, dist), Turned);
        camMap = CamMap;
        noiseOrigin = NoiseOrigin;
    }
    if (dens <= 0.0) return 0.0;
    if (Mode.x > 0.0 && dist < 8000.0) {
        for (int i = 0; i < HoleCount; i++) {
            float r = Holes[i].w;
            dens *= smoothstep(r, r * 1.8, distance(m, Holes[i].xyz));
        }
    }
    return dens;
}

// the ray's crossings with a sphere about c: (near, far), far < near: none
vec2 sphere(vec3 dir, vec3 c, float r) {
    // ray t·dir from the camera: t² − 2bt + q = 0 with b = dir·c, q = |c|² − r² (as a product: big numbers)
    float b = dot(dir, c);
    float lc = length(c);
    float q = (lc - r) * (lc + r);
    float disc = b * b - q;
    if (disc < 0.0) return vec2(1.0, -1.0);
    float s = sqrt(disc);
    return vec2(b - s, b + s);
}

vec3 light(float sunH) {
    float day = smoothstep(-0.12, 0.25, sunH);
    vec3 warm = vec3(1.0, 0.62, 0.38);
    return mix(warm, vec3(1.0), smoothstep(0.05, 0.4, sunH)) * day;
}

float hg(float mu, float g) {
    float g2 = g * g;
    return (1.0 - g2) / (4.0 * 3.14159 * pow(1.0 + g2 - 2.0 * g * mu, 1.5));
}

void main() {
    vec4 a = InvViewProj * vec4(ndc, -1.0, 1.0);
    vec4 b = InvViewProj * vec4(ndc, 1.0, 1.0);
    vec3 dir = normalize(b.xyz / b.w - a.xyz / a.w);

    float pixelAngle = max(length(dFdx(dir)), length(dFdy(dir)));

    // the ground (the sea's sphere) and the world drawn (its depth) stand in front of what is past them
    float limit = FAR;
    float depth = texture(SceneDepth, ndc * 0.5 + 0.5).r;
    if (depth < 1.0) {
        vec4 w = InvViewProj * vec4(ndc, depth * 2.0 - 1.0, 1.0);
        limit = length(w.xyz / w.w);
    }
    if (UsePlanetDepth != 0) {
        float d = texture(PlanetDepth, ndc * 0.5 + 0.5).r;
        if (d < 1.0) {
            vec4 w = PlanetInvViewProj * vec4(ndc, d * 2.0 - 1.0, 1.0);
            limit = min(limit, length(w.xyz / w.w));
        }
    }
    // DH uses its own depth buffer and projection. Compare distances in world units.
    if (DhDepthParams.x > 0.0) {
        float d = texture(DhDepth, ndc * 0.5 + 0.5).r;
        if (d != DhDepthParams.y) {
            float z = (d - 1.0) * DhDepthParams.x + 1.0;
            vec4 w = DhInvViewProj * vec4(ndc, z, 1.0);
            limit = min(limit, length(w.xyz / w.w));
        }
    }
    vec3 centre = vec3(0.0, -(Radius + CamAlt), 0.0);
    vec2 g = sphere(dir, centre, Radius);
    if (g.y >= g.x && g.x > 0.0) limit = min(limit, g.x);

    // Subtract the inner sphere from the visible chord. A grazing ray can cross
    // the layer twice, seeing distant cloud bases beyond the clear gap.
    vec2 lo = sphere(dir, centre, Radius + Layer.y), hi = sphere(dir, centre, Radius + Layer.z);
    float start = max(0.0, hi.x), end = min(limit, hi.y);
    if (end <= start) discard;
    bool gap = lo.y > lo.x && lo.y > start && lo.x < end;

    vec3 sunCol = light(SunDir.y);
    float day = smoothstep(-0.12, 0.2, SunDir.y);
    // the light of the sky round the clouds and the haze far off, by the sun; at night a faint grey (starlight,
    // the moon): dark shapes against the dark sky
    vec3 skyLight = vec3(0.45, 0.6, 0.85) * (0.17 + 0.83 * day);
    vec3 ambient = skyLight * 0.8 + vec3(0.04);
    vec3 haze = mix(vec3(0.03, 0.04, 0.06), vec3(0.68, 0.76, 0.88), day);
    float mu = dot(dir, SunDir);
    // more light scattered forward, round the sun (the silver edges), a little back
    float phase = min(mix(hg(mu, 0.6), hg(mu, -0.2), 0.3) * 4.0 * 3.14159 * 1.4, 2.0);

    vec3 col = vec3(0.0);
    float T = 1.0;
    // A ray crosses at most one layer thickness per segment. Sample that thickness
    // even when looking down from orbit. Use the angular pixel size to filter distant cells.
    for (int segment = 0; segment < 2; segment++) {
        float t0 = segment == 0 ? start : lo.y;
        float t1 = segment == 0 && gap ? lo.x : end;
        if (t1 > t0) {
            float span = t1 - t0;
            // Clip the last interval instead of moving every sample when the count changes.
            float spacing = clamp(max(65.0, t0 * pixelAngle), span / 192.0, span / 48.0);
            for (int i = 0; i < 192; i++) {
                float offset = float(i) * spacing;
                if (offset >= span) break;
                float dt = min(spacing, span - offset);
                float ts = t0 + offset + 0.5 * dt;
                vec3 m = toMap(dir * ts);
                float footprint = max(spacing, ts * pixelAngle);
                float d = density(m, footprint, ts);
                if (d > 0.001) {
                    // light: how much cloud lies towards the sun (the bases dark under thick clouds, the tops bright)
                    // (three samples out to 700 blocks: the middles of big clouds in their own shadow)
                    float od = density(m + SunDir * 60.0, max(footprint, 40.0), ts) * 100.0
                            + density(m + SunDir * 220.0, max(footprint, 120.0), ts) * 200.0
                            + density(m + SunDir * 700.0, max(footprint, 300.0), ts) * 450.0;
                    float lit = exp(-od * 0.012);
                    // a little light makes it in even deep (the many scatterings), dark crevices at the very edge (powder)
                    float powder = 1.0 - exp(-d * 2.5);
                    float hgt = clamp((m.y - Layer.y) / (Layer.z - Layer.y), 0.0, 1.0);
                    vec3 c = sunCol * (lit * phase + 0.21 * exp(-od * 0.002)) * mix(0.7, 1.0, powder)
                            + ambient * (mix(0.65, 0.42, day) + 0.62 * hgt);
                    // a film's curve: bright parts roll off instead of clipping to flat white
                    c = vec3(1.0) - exp(-c * 1.85);
                    // far off, into the haze, and thinner
                    float fade = smoothstep(12000.0, 85000.0, ts);
                    c = mix(c, haze, fade * 0.58);
                    float ext = exp(-d * dt * 0.009 * (1.0 - fade * 0.8));
                    col += T * (1.0 - ext) * c;
                    T *= ext;
                    if (T < 0.02) break;
                }
            }
        }
        if (!gap || T < 0.02) break;
    }
    float alpha = 1.0 - T;
    if (alpha <= 0.002) discard;
    fragColor = vec4(col, alpha);
}
