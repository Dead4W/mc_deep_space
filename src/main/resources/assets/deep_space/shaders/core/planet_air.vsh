#version 150

// a shell round a planet with air: unit sphere, scaled by Shell (its radius, body blocks)
in vec3 Position;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
// body (from the planet's centre) -> map directions at the viewer, from the camera
uniform mat4 PlanetMat;
uniform float Shell;

out vec3 bodyPos;

void main() {
    bodyPos = Position * Shell;
    gl_Position = ProjMat * ModelViewMat * PlanetMat * vec4(bodyPos, 1.0);
}
