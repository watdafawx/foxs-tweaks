#version 150

// Fox's Tweaks fake hologram light. Original code.
//
// A deferred point light drawn additively over the finished frame: the depth buffer gives each pixel's position in view
// space, screen derivatives give its surface normal, and every light adds colour by distance and by how much the
// surface faces it. Nothing is read from the colour buffer; the result is added with blend ONE, ONE.
//   LightA = view-space position xyz, radius (blocks)
//   LightB = colour rgb, strength
//   ProjInfo = projection m00, m11, m22, m32

uniform sampler2D SceneDepth;
uniform vec2 ScreenSize;
uniform vec4 ProjInfo;
uniform int LightCount;

uniform vec4 LightA0; uniform vec4 LightB0;
uniform vec4 LightA1; uniform vec4 LightB1;
uniform vec4 LightA2; uniform vec4 LightB2;
uniform vec4 LightA3; uniform vec4 LightB3;
uniform vec4 LightA4; uniform vec4 LightB4;
uniform vec4 LightA5; uniform vec4 LightB5;
uniform vec4 LightA6; uniform vec4 LightB6;
uniform vec4 LightA7; uniform vec4 LightB7;

in vec2 texCoord;

out vec4 fragColor;

vec3 contribution(vec3 p, vec3 n, vec4 a, vec4 b) {
    vec3 toLight = a.xyz - p;
    float dist = length(toLight);
    float r = max(a.w, 0.01);
    if (dist >= r)
        return vec3(0.0);
    float att = 1.0 - dist / r;
    att *= att;
    // Soft wrap: a surface edge-on to the light still catches some, one facing away much less.
    float facing = clamp(dot(n, toLight / max(dist, 1.0e-4)) * 0.5 + 0.5, 0.0, 1.0);
    return b.rgb * (att * b.w * (0.25 + 0.75 * facing));
}

void main() {
    float d = texture(SceneDepth, texCoord).r;
    if (d >= 0.99999)
        discard; // sky: nothing to light
    float ndcZ = d * 2.0 - 1.0;
    float dist = ProjInfo.w / (ndcZ + ProjInfo.z);
    vec2 ndc = texCoord * 2.0 - 1.0;
    vec3 p = vec3(ndc.x * dist / ProjInfo.x, ndc.y * dist / ProjInfo.y, -dist);
    vec3 n = cross(dFdx(p), dFdy(p));
    float nl = length(n);
    n = nl > 1.0e-8 ? n / nl : vec3(0.0, 0.0, 1.0);

    vec3 sum = vec3(0.0);
    if (LightCount > 0) sum += contribution(p, n, LightA0, LightB0);
    if (LightCount > 1) sum += contribution(p, n, LightA1, LightB1);
    if (LightCount > 2) sum += contribution(p, n, LightA2, LightB2);
    if (LightCount > 3) sum += contribution(p, n, LightA3, LightB3);
    if (LightCount > 4) sum += contribution(p, n, LightA4, LightB4);
    if (LightCount > 5) sum += contribution(p, n, LightA5, LightB5);
    if (LightCount > 6) sum += contribution(p, n, LightA6, LightB6);
    if (LightCount > 7) sum += contribution(p, n, LightA7, LightB7);
    fragColor = vec4(sum, 0.0);
}
