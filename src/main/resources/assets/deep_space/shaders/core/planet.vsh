#version 150

in vec3 Position;
in vec4 Color;
// x: the step along the radius to the coarser level's surface here; y: its colour (RGB packed in 24 bits)
in vec2 UV0;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
// planet mesh (space directions, from the planet's centre) -> map directions at the viewer, from the camera
uniform mat4 PlanetMat;
uniform vec3 SunDir;
uniform float Ambient;
// this level morphs into the coarser one between these horizontal distances; z: at least this much (a new tile)
uniform vec3 Morph;

out vec3 rel;
out vec4 vertexColor;
out float vertexLit;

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
    float lit = max(dot(Normal, SunDir), 0.0);
    vertexLit = lit;
    vertexColor = vec4(col * (Ambient + (1.0 - Ambient) * lit), 1.0);
}
