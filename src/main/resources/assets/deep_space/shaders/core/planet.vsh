#version 150

in vec3 Position;
in vec4 Color;
// x: the step along the radius to the coarser level's surface here; y: its colour (RGB packed in 24 bits)
in vec2 UV0;
// the coarser level's normal here: x y, z (shorts of ±32767)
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

void main() {
    // where the vertex is from the viewer, unmorphed: the morph must not depend on itself
    vec4 p0 = PlanetMat * vec4(Position, 1.0);
    float t = smoothstep(Morph.x, Morph.y, length(p0.xz));
    t = max(t, Morph.z);
    vec3 pos = Position + normalize(Position) * (UV0.x * t);
    vec4 p = PlanetMat * vec4(pos, 1.0);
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
