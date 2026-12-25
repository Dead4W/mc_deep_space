#version 150
in vec3 Position;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
out vec3 ray;

void main() {
    gl_Position = vec4(Position.xy, 1.0, 1.0);
    vec4 eye = inverse(ProjMat) * vec4(Position.xy, 0.0, 1.0);
    ray = transpose(mat3(ModelViewMat)) * eye.xyz;
}
