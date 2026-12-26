#version 150

in vec3 Position;
in vec4 Color;
// x: the step along the radius to the coarser level's surface here; y: its colour (RGB packed in 24 bits)
in vec2 UV0;
// the coarser level's normal here: x y, z (shorts of ±32767); UV2.y: which sample of its tile this is
in ivec2 UV1;
in ivec2 UV2;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
// planet mesh (space directions, from the planet's centre) -> map directions at the viewer, from the camera
uniform mat4 PlanetMat;
uniform vec3 SunDir;
uniform float Ambient;
// this level morphs into the coarser one between these horizontal distances; z: at least this much (a new tile)
uniform vec3 Morph;
// eclipses: the body that may stand between this one and the sun (its centre from this one's, body directions; its
// radius, 0: none), the sun's angular radius here, and whether the shadow glows red (its air bends sunlight in)
uniform vec4 Occluder;
uniform float SunRadius;
uniform float ShadowGlow;
// 1: laid out as the flat map around the viewer, bent down as Distant Horizons bends its ground; 0: the globe
uniform float Flat;
// this tile on that map, from the viewer: its first sample's x, z and the steps between samples (mesh blocks)
uniform vec4 Tile;
// how far down this image of the map lies while the map turns into the globe (mesh blocks)
uniform float Sink;

const int SAMPLES = 69; // PlanetTiles.W

out vec3 rel;
out vec4 vertexColor;
out float vertexLit;

// share of the sun's disc (angular radius rs) hidden by a disc of angular radius rb, s apart
float covered(float rs, float rb, float s) {
    if (s >= rs + rb) return 0.0;
    if (s <= abs(rs - rb)) return rb >= rs ? 1.0 : (rb * rb) / (rs * rs);
    float a = (s * s + rs * rs - rb * rb) / (2.0 * s * rs);
    float b = (s * s + rb * rb - rs * rs) / (2.0 * s * rb);
    float area = rs * rs * acos(clamp(a, -1.0, 1.0)) + rb * rb * acos(clamp(b, -1.0, 1.0))
            - 0.5 * sqrt(max(0.0, (-s + rs + rb) * (s + rs - rb) * (s - rs + rb) * (s + rs + rb)));
    return clamp(area / (3.14159265 * rs * rs), 0.0, 1.0);
}

// a point of the body, from the camera in map directions
vec4 place(vec3 body) {
    vec4 globe = PlanetMat * vec4(body, 1.0);
    if (Flat <= 0.0) return globe;
    vec3 centre = PlanetMat[3].xyz;
    float r = length(body);
    vec2 d = Tile.xy + vec2(float(UV2.y % SAMPLES), float(UV2.y / SAMPLES)) * Tile.zw;
    float along = length(d);
    float phi = min(along / r, 3.14159265); // no farther than the other side of the planet
    vec2 dir = along > 0.0 ? d / along : vec2(0.0);
    vec3 up = vec3(sin(phi) * dir.x, cos(phi), sin(phi) * dir.y);
    if (Flat < 1.0) {
        up = mix((globe.xyz - centre) / r, up, Flat);
        up /= max(length(up), 1e-4);
        // on the way ground that lay far off on the map may slide under nearer ground: keep it below
        r *= 1.0 - 0.01 * Flat * (1.0 - Flat) * phi * phi;
        r -= Sink * 4.0 * Flat * (1.0 - Flat);
    }
    return vec4(centre + up * r, 1.0);
}

void main() {
    // where the vertex is from the viewer, unmorphed: the morph must not depend on itself
    vec4 p0 = place(Position);
    float t = smoothstep(Morph.x, Morph.y, length(p0.xz));
    t = max(t, Morph.z);
    vec3 pos = Position + normalize(Position) * (UV0.x * t);
    vec4 p = place(pos);
    rel = p.xyz;
    gl_Position = ProjMat * ModelViewMat * p;
    int c = int(UV0.y + 0.5);
    vec3 coarse = vec3(float((c >> 16) & 255), float((c >> 8) & 255), float(c & 255)) / 255.0;
    vec3 col = mix(Color.rgb, coarse, t);
    vec3 coarseN = vec3(UV1, UV2.x) / 32767.0;
    vec3 n = normalize(mix(Normal, coarseN, t));
    float lit = max(dot(n, SunDir), 0.0);
    // in the other body's shadow: the share of the sun it hides from here (umbra and penumbra)
    float shade = 0.0;
    if (Occluder.w > 0.0) {
        vec3 to = Occluder.xyz - pos;
        float d = length(to);
        float rb = asin(min(1.0, Occluder.w / d));
        float s = atan(length(cross(to, SunDir)), dot(to, SunDir));
        shade = covered(SunRadius, rb, s);
    }
    vertexLit = lit * (1.0 - shade);
    vec3 glow = ShadowGlow * shade * lit * vec3(0.30, 0.07, 0.02); // a coppery Moon in the Earth's umbra
    vertexColor = vec4(col * (Ambient + (1.0 - Ambient) * lit * (1.0 - shade)) + glow, 1.0);
}
