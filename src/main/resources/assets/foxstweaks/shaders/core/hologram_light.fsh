#version 150

// Fox's Tweaks fake hologram light. Original code.
//
// A deferred point light drawn additively over the finished frame: the depth buffer gives each pixel's position in view
// space, screen derivatives give its surface normal, and every light adds colour by distance and by how much the
// surface faces it. Nothing is read from the colour buffer; the result is added with blend ONE, ONE.
//   LightA = view-space position xyz, radius (blocks)
//   LightB = colour rgb, strength
//   LightC = occlusion cube's low corner (camera-relative world xyz), atlas tile (-1: no occlusion, light passes walls)
//   LightD = animation mode (0 steady, 1 rotate/sweep, 2 prism, 3 disco, 4 rainbow cycle), phase (radians), 0, 0
//   ProjInfo = projection m00, m11, m22, m32
//   ViewMat = the view rotation (world to view), so transpose(mat3(ViewMat)) turns view offsets into world offsets
//
// Occlusion: FieldTex is an atlas of 64x64x64 cubes (one 512x512 tile each, 8x8 slices of 64x64) holding, per block, how
// much longer the way through air from the light is than the straight line (quarter blocks; 255 = unreachable). The
// excess is added to the distance, so a wall kills the light and a doorway or corner fades it. Sampled half a block in
// front of the surface and trilinearly (two bilinear taps), which gives the soft edge.

uniform sampler2D SceneDepth;
uniform sampler2D FieldTex;
uniform vec2 ScreenSize;
uniform vec4 ProjInfo;
uniform mat4 ViewMat;
uniform int LightCount;

uniform vec4 LightA0; uniform vec4 LightB0; uniform vec4 LightC0; uniform vec4 LightD0;
uniform vec4 LightA1; uniform vec4 LightB1; uniform vec4 LightC1; uniform vec4 LightD1;
uniform vec4 LightA2; uniform vec4 LightB2; uniform vec4 LightC2; uniform vec4 LightD2;
uniform vec4 LightA3; uniform vec4 LightB3; uniform vec4 LightC3; uniform vec4 LightD3;
uniform vec4 LightA4; uniform vec4 LightB4; uniform vec4 LightC4; uniform vec4 LightD4;
uniform vec4 LightA5; uniform vec4 LightB5; uniform vec4 LightC5; uniform vec4 LightD5;
uniform vec4 LightA6; uniform vec4 LightB6; uniform vec4 LightC6; uniform vec4 LightD6;
uniform vec4 LightA7; uniform vec4 LightB7; uniform vec4 LightC7; uniform vec4 LightD7;

in vec2 texCoord;

out vec4 fragColor;

const vec2 ATLAS = vec2(2048.0, 1024.0);
const float TAU = 6.28318530718;

vec3 spectrum(float h) {
    return 0.5 + 0.5 * cos(TAU * (h + vec3(0.0, 0.3333333, 0.6666667)));
}

float fieldExcess(vec4 c, vec3 p, vec3 nf) {
    vec3 w = transpose(mat3(ViewMat)) * (p + nf * 0.35);
    vec3 g = w - c.xyz;
    if (any(lessThan(g, vec3(0.0))) || any(greaterThanEqual(g, vec3(64.0))))
        return 64.0;
    vec2 tile = vec2(mod(c.w, 4.0), floor(c.w / 4.0)) * 512.0;
    float zc = g.z - 0.5;
    float zf = floor(zc);
    float t = zc - zf;
    float za = clamp(zf, 0.0, 63.0);
    float zb = clamp(zf + 1.0, 0.0, 63.0);
    vec2 xy = clamp(g.xy, vec2(0.5), vec2(63.5));
    vec2 pa = tile + vec2(mod(za, 8.0), floor(za / 8.0)) * 64.0 + xy;
    vec2 pb = tile + vec2(mod(zb, 8.0), floor(zb / 8.0)) * 64.0 + xy;
    float va = texture(FieldTex, pa / ATLAS).r;
    float vb = texture(FieldTex, pb / ATLAS).r;
    return mix(va, vb, t) * 63.75; // 255 / 4 quarter blocks
}

vec3 contribution(vec3 p, vec3 n, vec3 nf, vec4 a, vec4 b, vec4 c, vec4 d) {
    vec3 toLight = a.xyz - p;
    float dist = length(toLight);
    float r = max(a.w, 0.01);
    if (dist >= r)
        return vec3(0.0);
    float eff = dist;
    if (c.w >= 0.0)
        eff += fieldExcess(c, p, nf);
    if (eff >= r)
        return vec3(0.0);
    float att = 1.0 - eff / r;
    att *= att;
    // Soft wrap: a surface edge-on to the light still catches some, one facing away much less.
    float facing = clamp(dot(n, toLight / max(dist, 1.0e-4)) * 0.5 + 0.5, 0.0, 1.0);
    vec3 col = b.rgb;
    float modMask = 1.0;
    if (d.x > 0.5) {
        vec3 dirW = transpose(mat3(ViewMat)) * ((p - a.xyz) / max(dist, 1.0e-4));
        float az = atan(dirW.z, dirW.x);
        float el = asin(clamp(dirW.y, -1.0, 1.0));
        if (d.x < 1.5) {
            // Rotate: twin opposing sweeping beams in the light's chosen colour.
            float beam = pow(abs(cos(az - d.y)), 6.0);
            modMask = 0.14 + 1.35 * beam;
        } else if (d.x < 2.5) {
            // Prism: rotating spectral rainbow bands sweeping across walls and floors.
            float hue = fract((az - d.y) / TAU * 2.0 + el * 0.35);
            col = mix(spectrum(hue), b.rgb, 0.12);
            modMask = 0.78 + 0.42 * sin(az * 3.0 - d.y * 2.0 + el * 3.5);
        } else if (d.x < 3.5) {
            // Disco: rotating crystal-ball multi-coloured spots sweeping the room.
            float a1 = az - d.y;
            float spots = pow(abs(sin(a1 * 6.0) * cos(el * 5.0 + d.y * 0.35)), 4.0);
            float hue = fract(floor((a1 + 3.14159265) * 1.909859) * 0.19 + floor((el + 1.5707963) * 2.5) * 0.31 + d.y * 0.1);
            col = spectrum(hue);
            modMask = 0.12 + 1.7 * spots;
        } else {
            // Cycle: smooth full-room rainbow hue cycle.
            col = spectrum(fract(d.y * 0.15));
        }
    }
    return col * (att * b.w * modMask * (0.25 + 0.75 * facing));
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
    // The occlusion lookup needs a normal that points at the camera (towards the air in front of the surface).
    vec3 nf = dot(n, p) > 0.0 ? -n : n;

    vec3 sum = vec3(0.0);
    if (LightCount > 0) sum += contribution(p, n, nf, LightA0, LightB0, LightC0, LightD0);
    if (LightCount > 1) sum += contribution(p, n, nf, LightA1, LightB1, LightC1, LightD1);
    if (LightCount > 2) sum += contribution(p, n, nf, LightA2, LightB2, LightC2, LightD2);
    if (LightCount > 3) sum += contribution(p, n, nf, LightA3, LightB3, LightC3, LightD3);
    if (LightCount > 4) sum += contribution(p, n, nf, LightA4, LightB4, LightC4, LightD4);
    if (LightCount > 5) sum += contribution(p, n, nf, LightA5, LightB5, LightC5, LightD5);
    if (LightCount > 6) sum += contribution(p, n, nf, LightA6, LightB6, LightC6, LightD6);
    if (LightCount > 7) sum += contribution(p, n, nf, LightA7, LightB7, LightC7, LightD7);
    fragColor = vec4(sum, 0.0);
}
