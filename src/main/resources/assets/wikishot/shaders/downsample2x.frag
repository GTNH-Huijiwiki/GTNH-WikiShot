#version 130

uniform sampler2D source;
uniform int outputHeight;
out vec4 color;

ivec4 bytesAt(ivec2 position) {
    return ivec4(floor(texelFetch(source, position, 0) * 255.0 + 0.5));
}

void main() {
    // The first row returned by glReadPixels is the top row of the Java image.
    ivec2 p = ivec2(int(gl_FragCoord.x), outputHeight - 1 - int(gl_FragCoord.y)) * 2;
    ivec4 pixel = (bytesAt(p) + bytesAt(p + ivec2(1, 0)) + bytesAt(p + ivec2(0, 1))
        + bytesAt(p + ivec2(1, 1)) + 2) / 4;
    if (pixel.a == 0) pixel.rgb = ivec3(0);
    else if (pixel.a < 255) pixel.rgb = min(ivec3(255), (pixel.rgb * 255 + pixel.a / 2) / pixel.a);
    color = vec4(pixel) / 255.0;
}
