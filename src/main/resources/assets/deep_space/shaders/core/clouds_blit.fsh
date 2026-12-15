#version 150

// The clouds (drawn at half resolution, premultiplied) up onto the screen: nine bilinear taps close together, a
// light 3 × 3 texel blur, so the march's per-pixel dither melts away and the edges stay crisp.
uniform sampler2D Clouds;
uniform vec2 Texel;

in vec2 ndc;

out vec4 fragColor;

void main() {
    vec2 uv = ndc * 0.5 + 0.5;
    vec2 d = Texel * 0.8;
    vec4 c = texture(Clouds, uv) * 0.25;
    c += (texture(Clouds, uv + vec2(d.x, 0.0)) + texture(Clouds, uv - vec2(d.x, 0.0))
        + texture(Clouds, uv + vec2(0.0, d.y)) + texture(Clouds, uv - vec2(0.0, d.y))) * 0.125;
    c += (texture(Clouds, uv + d) + texture(Clouds, uv - d)
        + texture(Clouds, uv + vec2(d.x, -d.y)) + texture(Clouds, uv - vec2(d.x, -d.y))) * 0.0625;
    if (c.a <= 0.002) discard;
    fragColor = c;
}
