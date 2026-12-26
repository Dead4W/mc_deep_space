#version 150
in vec3 Position;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
out vec3 ray;

void main() {
    gl_Position = vec4(Position.xy, 1.0, 1.0);
    // from the near end of the pixel's line to the far one: the walking bob, which is in the projection, shifts both
    mat4 inv = inverse(ProjMat);
    vec4 near = inv * vec4(Position.xy, -1.0, 1.0), far = inv * vec4(Position.xy, 1.0, 1.0);
    ray = transpose(mat3(ModelViewMat)) * (far.xyz * near.w - near.xyz * far.w);
}
