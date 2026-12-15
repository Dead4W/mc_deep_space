#version 150

// the stars (POSITION_COLOR), dimmed round the sun: its glare outshines them
in vec3 Position;
in vec4 Color;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec4 ColorModulator;
// the sun's direction in the stars' axes; x of Glare: how strong its glare (0: none), y: the glare's angular radius
// (radians), z: the halo's
uniform vec3 SunDir;
uniform vec3 Glare;

out vec4 vertexColor;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    float a = acos(clamp(dot(normalize(Position), SunDir), -1.0, 1.0));
    // hidden in the glare, then fading back in through the halo and a little past it
    float k = Glare.x * (1.0 - smoothstep(Glare.y, Glare.z, a));
    vertexColor = Color * ColorModulator * (1.0 - k);
}
