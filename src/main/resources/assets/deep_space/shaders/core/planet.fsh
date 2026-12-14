#version 150

#moj_import <fog.glsl>

uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;
uniform int FogShape;
// this level of detail is drawn only between these horizontal distances from the viewer
uniform vec2 Rings;
// other planets seen through the air: their dark side lost in the sky, as the Moon by day
uniform float Haze;

in vec3 rel;
in vec4 vertexColor;
in float vertexLit;

out vec4 fragColor;

void main() {
    float d = length(rel.xz);
    if (d < Rings.x || d >= Rings.y) discard;
    vec4 c = linear_fog(vertexColor, fog_distance(rel, FogShape), FogStart, FogEnd, FogColor);
    // the lit side shines through the air (sky light adds to it); the night side is only sky
    float shine = sqrt(vertexLit);
    vec3 lit = max(c.rgb * 1.15, FogColor.rgb * 0.85 + c.rgb * 0.6);
    fragColor = vec4(mix(c.rgb, mix(FogColor.rgb, lit, shine), Haze), c.a);
}
