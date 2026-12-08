#version 150

// Fox's Tweaks hologram screen effects. Original code.
//
// Each effect moves where the frame is sampled, and may add light, split colours, average a few depth-checked taps
// (zoom streak, frost disc; at most 16) or recolour the result (tint, posterize, scanlines). All sizes in pixels:
//   LensA = centre x, centre y, core radius, field radius   (pixels)
//   LensB = strength, halo, centre distance (blocks), kind * 8 + style
//           kind: 0 lens, 1 ripple, 2 haze, 3 vortex, 4 chroma, 5 glitch, 6 zoom, 7 frost, 8 tint, 9 kaleido, 10 pixelate,
//                 11 shimmer, 12 caustics, 13 scanner, 14 rain, 15 shield, 16 lightning, 17 vhs,
//                 18 godrays, 19 sonar, 20 flare, 21 mist, 22 aurora, 23 starfield, 24 bubble,
//                 25 rift, 26 aether, 27 arc, 28 enchant,
//                 29 orrery, 30 orb, 31 helix, 32 hypercube, 33 slingring, 34 sparks
//   LensC = colour rgb, phase (radians: rotation speed x time + the layer's spin)
//   LensD = time (seconds x speed), pulse, fade, field radius (blocks)
//   LensE = twist (-1..1), count (the kind's option), shape (0 circle, 1 square, 2 diamond, 3 hex, 4 star, 5 arch)

uniform sampler2D SceneColor;
uniform sampler2D SceneDepth;
uniform sampler2D GodrayShadow;
uniform sampler2D SkyMasks;
uniform sampler2D SkyStart0; uniform sampler2D SkyEnd0; uniform vec4 SkyData0;
uniform sampler2D SkyStart1; uniform sampler2D SkyEnd1; uniform vec4 SkyData1;
uniform sampler2D SkyStart2; uniform sampler2D SkyEnd2; uniform vec4 SkyData2;
uniform sampler2D SkyStart3; uniform sampler2D SkyEnd3; uniform vec4 SkyData3;
uniform vec4 GodrayProjection;
uniform mat4 GodrayInverseView;
uniform mat4 InvViewProj;
uniform vec2 ScreenSize;
// The pixels copied into SceneColor/SceneDepth this frame (x0, y0, x1, y1); everything outside is stale.
uniform vec4 CopyRect;
uniform vec2 ProjAB;
uniform float DepthOk;
uniform int LensCount;

uniform vec4 LensA0; uniform vec4 LensB0; uniform vec4 LensC0; uniform vec4 LensD0; uniform vec4 LensE0;
uniform vec4 LensA1; uniform vec4 LensB1; uniform vec4 LensC1; uniform vec4 LensD1; uniform vec4 LensE1;
uniform vec4 LensA2; uniform vec4 LensB2; uniform vec4 LensC2; uniform vec4 LensD2; uniform vec4 LensE2;
uniform vec4 LensA3; uniform vec4 LensB3; uniform vec4 LensC3; uniform vec4 LensD3; uniform vec4 LensE3;

in vec2 texCoord;

out vec4 fragColor;

const float TAU = 6.28318530718;

// Distance from the camera in blocks for a point on screen (pixels). The Java side skips the whole pass when the depth
// copy failed; DepthOk only guards a stale uniform.
float sceneDistance(vec2 px) {
    if (DepthOk < 0.5)
        return -1.0e6; // everything counts as in front: no effect rather than an unprotected one
    float d = texture(SceneDepth, px / ScreenSize).r;
    return ProjAB.y / ((d * 2.0 - 1.0) + ProjAB.x);
}

float hash12(vec2 p) {
    vec3 q = fract(vec3(p.xyx) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}

float valueNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    float a = hash12(i);
    float b = hash12(i + vec2(1.0, 0.0));
    float c = hash12(i + vec2(0.0, 1.0));
    float d = hash12(i + vec2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

vec2 rotate(vec2 v, float a) {
    float s = sin(a);
    float c = cos(a);
    return vec2(c * v.x - s * v.y, s * v.x + c * v.y);
}

// 3D helpers for true-3D screen effects (orrery, orb, helix, hypercube).
vec3 rot3X(vec3 p, float a) { vec2 r = rotate(p.yz, a); return vec3(p.x, r.x, r.y); }
vec3 rot3Y(vec3 p, float a) { vec2 r = rotate(p.xz, a); return vec3(r.x, p.y, r.y); }
vec3 rot3Z(vec3 p, float a) { vec2 r = rotate(p.xy, a); return vec3(r.x, r.y, p.z); }

float segDist2D(vec2 p, vec2 a, vec2 b) {
    vec2 pa = p - a, ba = b - a;
    float h = clamp(dot(pa, ba) / max(dot(ba, ba), 1.0e-5), 0.0, 1.0);
    return length(pa - ba * h);
}

float noise3D(vec3 p) {
    float z0 = floor(p.z);
    float zf = fract(p.z);
    zf = zf * zf * (3.0 - 2.0 * zf);
    return mix(valueNoise(p.xy + z0 * 17.3), valueNoise(p.xy + (z0 + 1.0) * 17.3), zf);
}

// Boundary distance for the per-effect Shape option: 0 circle (exact length), 1 square, 2 diamond, 3 hex, 4 star, 5 arch.
float shapeDist(vec2 d, int shape) {
    if (shape <= 0)
        return length(d);
    vec2 a = abs(d);
    if (shape == 1)
        return max(a.x, a.y);
    if (shape == 2)
        return (a.x + a.y) * 0.70710678;
    if (shape == 3)
        return max(a.x * 0.8660254 + a.y * 0.5, a.y);
    if (shape == 4) {
        float r = length(d);
        float ang = atan(d.y, d.x);
        float star = 0.76 + 0.24 * cos(ang * 5.0 - 1.5708);
        return r / max(star, 0.3);
    }
    // 5 = portal arch: semicircular top, straight sides and flat bottom.
    return d.y > 0.0 ? length(d) : max(a.x, a.y);
}

struct Acc {
    vec2 off;      // where to sample, relative to this pixel
    vec3 light;    // added glow
    float keep;    // multiplies the sampled colour (black core)
    float chroma;  // red/blue split along the offset
    float nearest; // geometry closer than this is "in front" of an effect
    float touched;
    vec2 split;      // extra red/blue split (pixels), independent of the offset
    vec2 streak;     // zoom: average taps along this vector from the sample
    float steps;     // zoom: number of taps
    float blur;      // frost: disc radius of the taps (pixels)
    float tintMode;  // -1 none, 0 mono, 1 invert, 2 thermal, 3 sepia
    float tintAmt;
    vec3 tintCol;    // mono: colour the grey is multiplied by
    float levels;    // posterize steps (0 = off)
    float levelsAmt;
    float scan;      // CRT scanline period (pixels, 0 = off)
    float scanAmt;
    vec3 mulCol;     // multiplicative tint (water)
    float mulAmt;
    float gain;      // brightness multiplier (night vision), 1 = none
    float bloom;     // bright-pixel bloom amount (0 = off)
    float bloomR;    // bloom tap radius (pixels)
    float grain;     // film grain amount
    float grainT;    // grain seed (steps over time)
    float desat;     // 0..1 toward grey
    float vig;       // 0..1 darkening toward the rim
    float ana;       // 1 = green taken from the blue tap (red-cyan anaglyph)
    float bleed;     // VHS: base distance (pixels) red and blue smear to the right; grows with the brightness it samples
};

// Water caustics: three warped, ridged sine layers; the bright lines are where the layers' zero crossings meet.
float causticPattern(vec2 p, float t) {
    float v = 0.0;
    for (int i = 0; i < 3; i++) {
        float fi = float(i);
        vec2 q = rotate(p, 0.9 * fi + 0.3) * (1.0 + 0.45 * fi);
        q += vec2(sin(q.y * 1.3 + t * (0.7 + 0.3 * fi)), cos(q.x * 1.1 - t * (0.6 + 0.25 * fi))) * 0.7;
        v += 1.0 - abs(sin(q.x + sin(q.y * 0.9 + t * 0.5)));
    }
    return pow(clamp(v / 3.0, 0.0, 1.0), 7.0); // 9: thin sharp light lines, not a soft glow
}

// Hexagon tiling: returns the position inside the cell (xy) and the cell id (zw). Cell size is 1 across the flats.
vec4 hexCell(vec2 uv) {
    vec2 r = vec2(1.0, 1.7320508);
    vec2 h = r * 0.5;
    vec2 a = mod(uv, r) - h;
    vec2 b = mod(uv - h, r) - h;
    vec2 gv = dot(a, a) < dot(b, b) ? a : b;
    return vec4(gv, uv - gv);
}

float hexDist(vec2 p) {
    p = abs(p);
    return max(dot(p, vec2(0.5, 0.8660254)), p.x); // 0 in the middle of a cell, 0.5 on its edge
}

struct Drop {
    vec2 off;     // how far to move the sample (cells, 1 cell = 1 column wide): inside a drop the picture is flipped
    float mask;   // drop / trail coverage
    float light;  // specular glint
    float dark;   // dark lower edge of a drop
};

// Drops that slide down a column of glass, each with a long thin trail above it (where it has been). Every column
// scrolls at its own speed. uv is in column widths (y up); a cell is 3 widths tall so the trail fits inside it. The drop
// flips the picture like a water lens; the trail is a narrow cylindrical lens (a mirrored sliver of the picture).
Drop slideDrops(vec2 uv, float t, float seed, float chance, float size, float speed) {
    float col = floor(uv.x);
    float spd = (0.05 + 0.13 * hash12(vec2(col, seed + 2.7))) * speed;
    vec2 v = vec2(uv.x, uv.y / 3.0 + t * spd + hash12(vec2(col, seed + 9.1)) * 8.0);
    vec2 id = floor(v);
    vec2 f = fract(v) - 0.5;
    float h = hash12(id + seed);
    float on = step(1.0 - chance, h);
    float cx = (hash12(id + seed + 4.1) - 0.5) * 0.3;
    float cy = -0.12 - 0.26 * hash12(id + seed + 7.7);
    vec2 q = vec2(f.x - cx, (f.y - cy) * 3.0); // column widths, y up, origin at the drop
    vec2 rad = vec2(0.27, 0.36) * size;
    vec2 p = q / rad;
    float dd = length(p);
    float drop = (1.0 - smoothstep(0.82, 1.0, dd)) * on;
    float above = q.y;
    float len = (1.2 + 0.6 * hash12(id + seed + 1.9)) * size;
    float tx = q.x - 0.07 * sin(above * 5.0 + h * 40.0) * step(0.0, above);
    float tw = (0.07 + 0.05 * (1.0 - clamp(above / len, 0.0, 1.0))) * size;
    float trail = on * step(0.0, above) * (1.0 - smoothstep(0.5 * tw, tw, abs(tx)))
            * (1.0 - smoothstep(0.1 * len, len, above));
    Drop o;
    o.off = -p * rad * 2.0 * drop + vec2(-clamp(tx / tw, -1.0, 1.0) * 0.9 * size, -0.12 * size) * trail * (1.0 - drop);
    o.mask = max(drop, trail);
    float spec = 1.0 - smoothstep(0.0, 0.3, length(p - vec2(-0.3, 0.4)));
    o.light = spec * drop + trail * (0.1 + 0.3 * smoothstep(0.55, 0.95, abs(tx) / tw));
    o.dark = max(on * smoothstep(0.55, 0.95, dd) * (1.0 - smoothstep(0.95, 1.05, dd)) * (0.55 - 0.45 * p.y / max(dd, 0.001)), trail * 0.25 * (1.0 - smoothstep(0.3, 0.8, abs(tx) / tw)));
    return o;
}

// Small drops that stay where they are, each swelling and shrinking slowly.
Drop staticDrops(vec2 uv, float t, float seed, float chance) {
    vec2 id = floor(uv);
    vec2 f = fract(uv) - 0.5;
    float h = hash12(id + seed);
    float on = step(1.0 - chance, h);
    float life = 0.5 + 0.5 * sin(t * (0.25 + 0.4 * hash12(id + seed + 1.3)) + h * 40.0);
    vec2 c = (vec2(hash12(id + seed + 4.1), hash12(id + seed + 7.7)) - 0.5) * 0.45;
    float rad = max((0.17 + 0.14 * hash12(id + seed + 2.2)) * smoothstep(0.0, 0.4, life), 0.001);
    vec2 p = (f - c) / rad;
    float dd = length(p);
    float drop = (1.0 - smoothstep(0.82, 1.0, dd)) * on;
    Drop o;
    o.off = -p * rad * 2.0 * drop;
    o.mask = drop;
    o.light = (1.0 - smoothstep(0.0, 0.3, length(p - vec2(-0.3, 0.4)))) * drop;
    o.dark = on * smoothstep(0.55, 0.95, dd) * (1.0 - smoothstep(0.95, 1.05, dd)) * (0.55 - 0.45 * p.y / max(dd, 0.001));
    return o;
}

vec3 heatPalette(float l) {
    // Heat camera: black, blue, magenta, red, yellow, white.
    float h = clamp(l, 0.0, 1.0) * 5.0;
    vec3 k0 = vec3(0.0, 0.0, 0.05), k1 = vec3(0.1, 0.0, 0.6), k2 = vec3(0.75, 0.0, 0.6),
         k3 = vec3(1.0, 0.15, 0.0), k4 = vec3(1.0, 0.85, 0.0), k5 = vec3(1.0);
    return h < 1.0 ? mix(k0, k1, h) : h < 2.0 ? mix(k1, k2, h - 1.0) : h < 3.0 ? mix(k2, k3, h - 2.0)
            : h < 4.0 ? mix(k3, k4, h - 3.0) : mix(k4, k5, h - 4.0);
}

// Kinds 3..17. Everything is scaled by w (fade x depth band) so geometry in front of the effect stays untouched.
void applyNewFx(int kind, int style, vec4 A, vec4 B, vec4 C, vec4 D, vec4 E, vec2 frag, float fragDist, vec2 d,
                float r, vec2 dir, float edge, float t, float strength, vec3 col, float halo, float w, inout Acc acc) {
    float field = A.w;
    float q = r / field;
    float hardE = 1.0 - smoothstep(field * 0.92, field, r); // crisp rim for effects that read as a window
    float count = E.y;
    if (kind == 3) {
        // Vortex: the picture is turned around the centre, most in the middle. Timewarp swings back and forth and
        // breathes in and out. Glowing arms follow the twist.
        float amt = strength * edge;
        float spin;
        float scaleR = 1.0;
        if (style == 0) {
            spin = amt * 3.2 * (1.0 - q) * (1.0 - q) * (1.0 + 0.15 * sin(t * TAU * 0.5));
        } else {
            spin = amt * 3.0 * (1.0 - q) * sin(t * TAU * 0.35);
            scaleR = 1.0 - 0.2 * amt * (1.0 - q) * (0.5 + 0.5 * sin(t * TAU * 0.7));
            acc.chroma = max(acc.chroma, 0.02 * amt * w);
        }
        vec2 target = A.xy + rotate(d * scaleR, spin);
        acc.off += (target - frag) * w;
        float arms = max(1.0, floor(count + 0.5));
        float ang = atan(d.y, d.x);
        float band = 0.5 + 0.5 * cos(arms * (ang - C.w - t * TAU * 0.25) + q * 9.0);
        acc.light += col * halo * pow(band, 6.0) * edge * (1.0 - q) * 0.7 * w;
    } else if (kind == 4) {
        if (style == 0) {
            // Burst: red and blue pushed apart along the radius, stronger along a few turning rays; the centre stays sharp.
            float rays = max(2.0, floor(count + 0.5));
            float ang = atan(d.y, d.x);
            float ray = 0.55 + 0.45 * cos(ang * rays + C.w + t * TAU * 0.2);
            float amt = strength * edge * (0.75 + 0.25 * sin(t * TAU)) * ray * smoothstep(0.0, 0.35, q);
            acc.split += dir * amt * min(field * 0.08, 18.0) * w;
        } else {
            // Tear: horizontal bands; a few of them jump sideways with their colours torn apart, a new pick 5x a second.
            float bands = max(2.0, floor(count + 0.5));
            float idx = floor((frag.y - A.y + field) / (2.0 * field / bands));
            float stepT = floor(t * 5.0);
            float on = step(0.55, hash12(vec2(idx, stepT)));
            float s = (hash12(vec2(idx + 3.7, stepT)) - 0.5) * 2.0;
            acc.split += vec2(s * strength * min(field * 0.1, 24.0) * on + strength * 1.5, 0.0) * hardE * w;
            acc.off.x += s * strength * min(field * 0.05, 12.0) * on * hardE * w;
        }
    } else if (kind == 5) {
        // Glitch: strips (or squares) jump sideways for a moment, 6 new picks a second; more strength = more of them.
        float n = max(2.0, floor(count + 0.5));
        float stepT = floor(t * 6.0);
        float jump = min(field * 0.3, 60.0) * strength;
        float chance = 1.0 - 0.35 * min(strength, 2.0);
        if (style == 0) {
            float idx = floor((frag.y - A.y + field) / (2.0 * field / n));
            float on = step(chance, hash12(vec2(idx, stepT)));
            float s = hash12(vec2(idx + 11.3, stepT)) - 0.5;
            acc.off.x += s * 2.0 * jump * on * hardE * w;
            acc.split.x += (s * 6.0 + 1.0) * on * strength * hardE * w;
        } else {
            float cs = 2.0 * field / n;
            vec2 cell = floor((frag - A.xy + field) / cs);
            float on = step(chance + 0.05, hash12(cell + stepT * 7.13));
            vec2 j = (vec2(hash12(cell + vec2(1.7, stepT)), hash12(cell + vec2(stepT, 4.3))) - 0.5) * 2.0;
            acc.off += floor(j * 2.0 + 0.5) * 0.5 * cs * on * hardE * w; // whole half-cells: blocky
            acc.split += vec2(3.0, 0.0) * on * strength * hardE * w;
            float m = on * hardE * w;
            if (m > 0.5) {
                acc.levels = acc.levels > 0.0 ? min(acc.levels, 3.0) : 3.0;
                acc.levelsAmt = max(acc.levelsAmt, m);
            }
        }
    } else if (kind == 6) {
        // Zoom blur: the picture is pulled toward the centre and smeared along the radius. Impact punches in every
        // two time units and settles; its flash fades with it.
        float k = style == 1 ? exp(-fract(t * 0.5) * 5.0) : 1.0;
        float amt = strength * k * edge;
        acc.off += -d * 0.12 * amt * w;
        acc.streak += -d * min(0.35 * amt, 0.9) * w;
        acc.steps = max(acc.steps, clamp(floor(count + 0.5), 4.0, 16.0));
        acc.light += col * halo * (style == 1 ? k : 0.35) * (1.0 - q) * (1.0 - q) * 0.5 * w;
    } else if (kind == 7) {
        // Frosted glass: grain jitters the sample and a small disc blur softens it. Focus blurs only what lies behind
        // the centre, more the farther it is (depth of field around the effect).
        float grain = clamp(floor(count + 0.5), 2.0, 16.0);
        vec2 cellP = floor(frag / grain);
        vec2 n = vec2(hash12(cellP), hash12(cellP + 19.7)) - 0.5;
        if (style == 0) {
            acc.off += n * grain * 1.5 * min(strength, 2.0) * hardE * w;
            acc.blur = max(acc.blur, min(field * 0.05, 10.0) * strength * hardE * w);
            acc.light += col * halo * 0.12 * hardE * w;
        } else {
            float behind = clamp((fragDist - B.z) / max(D.w * 3.0, 1.0), 0.0, 1.0);
            acc.blur = max(acc.blur, min(field * 0.06, 12.0) * strength * behind * hardE * w);
            acc.off += n * grain * 0.5 * behind * min(strength, 2.0) * hardE * w;
            acc.light += col * halo * 0.05 * behind * hardE * w;
        }
    } else if (kind == 8) {
        // Colour zone: recolours what is inside (mono / invert / thermal / sepia), optional posterize.
        float amt = clamp(strength, 0.0, 1.0) * hardE * w;
        if (amt > acc.tintAmt) {
            acc.tintMode = float(style);
            acc.tintCol = mix(vec3(1.0), col * 1.25, clamp(halo, 0.0, 1.0) * 0.8);
            acc.tintAmt = amt;
        }
        float lv = floor(count + 0.5);
        if (lv < 31.5 && amt > 0.01) {
            acc.levels = acc.levels > 0.0 ? min(acc.levels, lv) : lv;
            acc.levelsAmt = max(acc.levelsAmt, amt);
        }
    } else if (kind == 9) {
        // Portal / kaleidoscope: the field is folded into mirrored wedges that turn with the phase. Portal also
        // streams the picture outward through a tunnel and lights a rim.
        float n = max(2.0, floor(count + 0.5));
        float seg = TAU / n;
        float a = mod(atan(d.y, d.x) - C.w, seg);
        a = min(a, seg - a);
        float rr = r;
        if (style == 0)
            rr = field * (0.12 + 0.7 * fract(q * 0.8 - t * 0.2));
        vec2 target = A.xy + vec2(cos(a + C.w), sin(a + C.w)) * rr;
        float m = clamp(strength, 0.0, 1.0) * (1.0 - smoothstep(field * 0.8, field, r));
        acc.off += (target - frag) * m * w;
        float rim = exp(-pow((q - 0.86) / 0.05, 2.0));
        acc.light += col * halo * rim * (style == 0 ? 1.2 : 0.5) * w;
        if (style == 0)
            acc.light += col * halo * 0.4 * exp(-q * 6.0) * w;
    } else if (kind == 10) {
        // Pixelate: every pixel shows its cell's centre. CRT adds a bulge, scanlines and a slight colour fringe.
        float cs = max(2.0, 2.0 * field / max(4.0, floor(count + 0.5)) * clamp(strength, 0.3, 3.0));
        float m = hardE * w;
        if (m > 0.5) {
            vec2 local = frag - A.xy;
            if (style == 1)
                local *= 1.0 - 0.12 * q * q;
            vec2 snapped = A.xy + (floor(local / cs) + 0.5) * cs;
            acc.off += snapped - frag;
            if (style == 1) {
                acc.scan = max(2.0, cs * 0.5);
                acc.scanAmt = max(acc.scanAmt, 0.35);
                acc.split.x += 1.0;
            }
        }
    } else if (kind == 11) {
        // Heat shimmer: hot air RISES. Noise scrolls upward through the field and rising bands stretch and shake the
        // picture, strongest near the bottom (where the heat comes from) and fading toward the top; forge is hotter
        // and lights a glow at the bottom. Waves = wavelengths across the field.
        float waves = max(2.0, floor(count + 0.5));
        float wl = 2.0 * field / waves;
        float fall = 1.0 - smoothstep(field * 0.4, field, r);
        float low = clamp(0.5 - d.y / (2.0 * field), 0.0, 1.0); // 1 at the bottom of the field, 0 at the top
        float src = style == 1 ? 0.3 + 0.5 * low + 1.2 * low * low : 0.4 + 1.2 * low;
        vec2 np = vec2(d.x / wl * 1.1, d.y / wl * 0.8 - t * 1.25); // pattern moves up as t grows
        vec2 n = vec2(valueNoise(np), valueNoise(np + vec2(31.7, 11.3))) - 0.5;
        float ph = d.y / wl * TAU * 0.9 - t * TAU * 0.9; // bands run up
        float amp = strength * min(field * 0.09, 22.0) * fall * src * w;
        acc.off.x += (n.x * 1.7 + sin(ph + n.x * 3.0) * 0.55) * amp;
        acc.off.y += (n.y * 1.2 + sin(ph * 0.6 + d.x / wl * 1.7) * 0.3) * amp;
        acc.light += col * halo * (style == 1 ? low * low * (0.22 + 0.08 * sin(t * TAU * 1.7)) : 0.05) * fall * w;
    } else if (kind == 12) {
        // Underwater caustics: a blue-green tint, a gentle wobble and moving bright caustic bands. Deep darkens and
        // fogs what lies farther behind the centre. Scale = pattern cells across the field.
        float soft = 1.0 - smoothstep(field * 0.6, field, r);
        float cells = max(3.0, floor(count + 0.5));
        vec2 p = d / (2.0 * field) * cells;
        float caus = causticPattern(p, t * 1.1);
        float deep = style == 1 ? 1.0 : 0.0;
        float amt = clamp(strength, 0.0, 1.5) * soft * w;
        // Saturated water colour: push the colour away from grey so the tint reads as water, not a pale wash.
        vec3 wcol = clamp(mix(vec3(dot(col, vec3(0.2126, 0.7152, 0.0722))), col, 1.8), 0.0, 1.4) * (1.05 - 0.35 * deep);
        acc.mulCol = mix(acc.mulCol, mix(vec3(1.0), wcol, 0.85), clamp(amt, 0.0, 1.0));
        acc.mulAmt = max(acc.mulAmt, clamp(amt * 1.25, 0.0, 1.0));
        acc.off += vec2(sin(p.y * 2.1 + t * TAU * 0.4), cos(p.x * 2.1 + t * TAU * 0.33)) * min(field * 0.012, 5.0) * amt;
        float fog = deep * clamp((fragDist - B.z + D.w) / (2.0 * D.w), 0.0, 1.0);
        acc.keep = min(acc.keep, 1.0 - 0.55 * fog * soft * w);
        // Bright, sharp light bands, plus a faint lift so the dark parts take the water colour too.
        acc.light += mix(wcol, vec3(1.0), 0.3) * caus * halo * 3.2 * (1.0 - 0.3 * deep) * soft * w
                + wcol * (0.06 + 0.1 * fog) * soft * w;
    } else if (kind == 13) {
        // Night vision / thermal scanner: green (or heat palette) picture with grain, scanlines, a vignette, a bloom
        // on bright pixels and a bar that sweeps up the field.
        float inE = 1.0 - smoothstep(field * 0.82, field, r);
        float amt = clamp(strength, 0.0, 1.0) * inE * w;
        if (amt > acc.tintAmt) {
            acc.tintMode = style == 0 ? 0.0 : 2.0;
            acc.tintCol = col * 1.25;
            acc.tintAmt = amt;
        }
        acc.gain = max(acc.gain, 1.0 + (style == 0 ? 1.3 : 0.5) * clamp(strength, 0.0, 2.0) * inE * w);
        acc.grain = max(acc.grain, 0.03 * count * inE * w);
        acc.grainT = floor(t * 18.0);
        acc.vig = max(acc.vig, smoothstep(0.35, 1.0, q) * 0.9 * w);
        acc.scan = max(acc.scan, 3.0);
        acc.scanAmt = max(acc.scanAmt, 0.2 * inE * w);
        acc.bloom = max(acc.bloom, halo * inE * w);
        acc.bloomR = max(acc.bloomR, min(field * 0.04, 10.0) + 2.0);
        float bar = fract(t * 0.25);
        float by = A.y - field + bar * 2.0 * field;
        acc.light += mix(col, vec3(1.0), 0.3) * 0.3 * exp(-pow((frag.y - by) / (field * 0.025 + 2.0), 2.0)) * inE * w;
    } else if (kind == 14) {
        // Rain on glass: big drops slide down with long thin trails behind them (each trail is a narrow lens that
        // mirrors a sliver of the picture), small drops sit still and swell; every drop flips the picture like water and
        // has a glint and a dark lower edge. Downpour has more drops and they run faster. Drops = columns across the field.
        float soft = 1.0 - smoothstep(field * 0.85, field, r);
        float pour = style == 1 ? 1.0 : 0.0;
        float cols = max(4.0, floor(count + 0.5)) * mix(1.15, 0.9, pour);
        float cellPx = 2.0 * field / cols;
        vec2 uv = d / cellPx; // pixel y grows upward; the layer scrolls its pattern so drops run down
        Drop sl = slideDrops(uv, t, 11.0, mix(0.7, 1.0, pour), mix(1.2, 1.35, pour), mix(1.0, 2.4, pour));
        Drop st = staticDrops(uv * 2.0 + 5.0, t * (1.0 + pour), 31.0, mix(0.75, 0.95, pour));
        acc.off += (sl.off + st.off * 0.5) * cellPx * strength * soft * w;
        acc.blur = max(acc.blur, (style == 1 ? 2.2 : 1.4) * min(max(strength, 0.3), 1.6) * soft * w);
        acc.keep = min(acc.keep, 1.0 - 0.3 * max(sl.dark, st.dark) * soft * w);
        acc.light += col * halo * (sl.light * 1.1 + st.light * 0.8 + max(sl.mask, st.mask) * 0.06 + 0.03) * soft * w;
    } else if (kind == 15) {
        // Hex shield dome: the front of a sphere around the centre. Hexagons (or energy bands) light up as a wave runs
        // from the front pole to the rim, the rim glows, and a bright line marks where geometry cuts the sphere. The
        // depth test in applyFx is exact for this kind (margin = the sphere's own front), so walls in front stay clear.
        float R = D.w;
        float focal = A.w * B.z / max(R, 0.01);
        float nz = sqrt(max(1.0 - q * q, 0.0));
        vec2 lat = d / max(focal, 1.0) * fragDist;
        float dz = fragDist - B.z;
        float dist3 = length(vec3(lat, dz));
        float contact = exp(-pow((dist3 - R) / (R * 0.045 + 0.04), 2.0));
        float inside = 1.0 - smoothstep(0.975, 1.0, q);
        float lon = atan(d.x / field, nz) + t * 0.05;
        float lat2 = asin(clamp(d.y / field, -1.0, 1.0));
        float cells = max(4.0, floor(count + 0.5));
        float wave = fract(t * 0.35);
        float ang = acos(clamp(nz, 0.0, 1.0)) / 1.5708; // 0 at the pole facing the camera, 1 at the rim
        float ring = exp(-pow((ang - wave * 1.15) / 0.13, 2.0)) * (1.0 - wave * 0.8) * (0.4 + D.y * 1.2);
        float rimF = pow(q, 3.5);
        float shell;
        if (style == 0) {
            vec2 hp = vec2(lon, lat2) * cells * 0.5;
            vec4 hc = hexCell(hp);
            float edgeD = hexDist(hc.xy);
            float lines = smoothstep(0.40, 0.48, edgeD);
            float lit = hash12(hc.zw);
            shell = lines * (0.45 + 0.9 * ring) + ring * (0.25 + 0.6 * lit) * (1.0 - lines) + 0.05;
        } else {
            float bands = 0.5 + 0.5 * sin(lat2 * cells * 1.4 - t * TAU * 0.6 + sin(lon * 3.0 + t) * 1.2);
            shell = pow(bands, 6.0) * (0.5 + ring * 1.2) + ring * 0.35 + 0.10;
        }
        float amt = clamp(strength, 0.0, 2.0);
        acc.light += col * halo * (shell * 0.6 + rimF * 0.9) * inside * amt * w
                + mix(col, vec3(1.0), 0.5) * contact * halo * 1.1 * amt * w;
        acc.off += dir * pow(q, 4.0) * min(field * 0.015, 4.0) * amt * inside * w;
    } else if (kind == 16) {
        // Lightning flash: every Gap time units one strike lands at a hashed moment (and often a quick second one); the
        // flash washes the field out toward the colour and fades in about half a unit. Storm also darkens the field
        // between flashes and draws a jagged bolt while one is lit.
        float period = max(2.0, count);
        float n = floor(t / period);
        float s = t - n * period - period * (0.15 + 0.55 * hash12(vec2(n, 3.1)));
        float f = s > 0.0 ? exp(-s * 7.0) : 0.0;
        float s2 = s - 0.22 - 0.1 * hash12(vec2(n, 5.5));
        if (s2 > 0.0 && hash12(vec2(n, 9.9)) > 0.3)
            f = max(f, 0.7 * exp(-s2 * 9.0));
        float soft = 1.0 - smoothstep(field * 0.3, field, r);
        vec3 flashCol = mix(col, vec3(1.0), 0.45);
        acc.light += flashCol * f * clamp(strength, 0.0, 2.5) * 1.15 * soft * w;
        if (style == 1) {
            acc.keep = min(acc.keep, 1.0 - 0.16 * (1.0 - f) * soft * w);
            float bx = A.x + (hash12(vec2(n, 8.8)) - 0.5) * field * 0.9;
            float dy = (frag.y - A.y) / field;
            float jag = (valueNoise(vec2(dy * 7.0, n * 13.0)) - 0.5) * field * 0.35
                    + (valueNoise(vec2(dy * 19.0, n * 5.0)) - 0.5) * field * 0.08;
            float dx = abs(frag.x - (bx + jag));
            float bw = max(1.0, field * 0.006) * (1.0 + f * 2.5);
            float along = smoothstep(-0.9, -0.75, dy) * (1.0 - smoothstep(0.92, 1.0, dy));
            float bolt = exp(-pow(dx / bw, 2.0)) * along;
            float glow = exp(-dx / (field * 0.04 + 1.0)) * along;
            acc.light += (vec3(1.0) * bolt * 1.4 + col * glow * 0.35) * halo * f * soft * w;
        }
    } else if (kind == 17) {
        // VHS: tracking bands that shake sideways (one bright band creeps up the picture), colour bleed to the right,
        // a noisy bright jitter line, scanlines, grain and slightly washed colours. Anaglyph: red and cyan images
        // shifted apart by depth, nothing at the effect's own distance, nearer one way and farther the other.
        // Bands = tracking bands (VHS) or depth (anaglyph, x1/8).
        float soft = 1.0 - smoothstep(field * 0.85, field, r);
        if (style == 0) {
            float bands = max(2.0, floor(count + 0.5));
            float stepT = floor(t * 8.0);
            float idx = floor((frag.y - A.y + field) / (2.0 * field / bands));
            float on = step(0.78, hash12(vec2(idx, stepT)));
            float s = hash12(vec2(idx + 5.5, stepT)) - 0.5;
            float dyn = d.y / field;
            float track = exp(-pow((dyn - (fract(t * 0.12) * 2.0 - 1.0)) / 0.12, 2.0));
            float rowJit = hash12(vec2(floor(frag.y * 0.5), floor(t * 30.0))) - 0.5;
            // Tape-noise bands: a few rows of snow that crawl up the picture and tear it sideways.
            float bandPos = frag.y / (field * 0.5 + 8.0) - t * 0.35;
            float bi = floor(bandPos);
            float bf = fract(bandPos);
            float bandM = step(0.55, hash12(vec2(bi, 7.7))) * smoothstep(0.0, 0.02, bf) * (1.0 - smoothstep(0.08, 0.16, bf));
            float snow = hash12(vec2(floor(frag.x * 0.5), floor(frag.y) + stepT * 31.0));
            // The wobbling jitter line: a thick bright line that sways and shoves the picture sideways.
            float yj = A.y - field + fract(t * 0.2) * 2.0 * field + sin(t * 4.0 + frag.x * 0.03) * field * 0.012;
            float ln = exp(-pow((frag.y - yj) / (2.0 + field * 0.012), 2.0));
            float lineJit = hash12(vec2(floor(frag.y), floor(t * 30.0))) - 0.5;
            float shake = on * s * 2.0 * min(field * 0.08, 30.0) + track * rowJit * min(field * 0.12, 40.0)
                    + sin(frag.y * 0.05 + t * 5.0) * min(field * 0.004, 1.5)
                    + bandM * (snow - 0.5) * 10.0 + ln * lineJit * min(field * 0.12, 36.0);
            acc.off.x += shake * strength * soft * w;
            acc.streak += vec2(min(field * 0.03, 12.0), 0.0) * strength * soft * w;
            acc.steps = max(acc.steps, 6.0);
            acc.split.x += (1.5 + track * 3.0) * strength * soft * w;
            acc.bleed = max(acc.bleed, min(field * 0.12, 40.0) * min(strength, 2.0) * soft * w);
            acc.light += vec3(snow) * bandM * 0.55 * soft * w + vec3(hash12(frag + stepT)) * ln * halo * 0.9 * soft * w;
            acc.scan = max(acc.scan, 3.0);
            acc.scanAmt = max(acc.scanAmt, 0.2 * soft * w);
            acc.grain = max(acc.grain, 0.14 * soft * w);
            acc.grainT = floor(t * 24.0);
            acc.desat = max(acc.desat, 0.28 * soft * w);
        } else {
            // Red-cyan 3D: the split follows the parallax of what is at this pixel, 1 at the effect's own distance,
            // more for nearer things (clamped), almost none far away. No constant offset, so a flat wall splits by its
            // distance and the ground gets wider fringes toward you.
            float depthScale = max(2.0, floor(count + 0.5)) / 8.0;
            float near = clamp(B.z / max(fragDist, 0.5), 0.0, 2.0);
            acc.split.x += near * strength * depthScale * min(field * 0.09, 32.0) * soft * w;
            acc.ana = max(acc.ana, soft * w);
        }
    } else if (kind == 18) {
        // Godrays (volumetric light shafts): subtle, cinematic screen-space raymarch toward the centre using
        // SceneDepth so pillars, trees and doorframes carve soft volumetric shadow gaps through translucent shafts.
        // Styles: 0 rays (radial atmospheric shafts), 1 beam (angled spotlight/window beam), 2 holy (soft shafts + dust).
        vec2 lo = CopyRect.xy + 0.5;
        vec2 hi = CopyRect.zw - 0.5;
        float jit = hash12(frag);
        float sum = 0.0;
        float weightSum = 0.0;
        for (int i = 0; i < 20; i++) {
            float f = (float(i) + jit) / 20.0;
            vec2 p = clamp(mix(frag, A.xy, f), lo, hi);
            float pd = sceneDistance(p);
            float vis = smoothstep(B.z - 0.85, B.z - 0.15, pd);
            float decay = exp(-f * 1.45);
            sum += vis * decay;
            weightSum += decay;
        }
        float lit = sum / max(weightSum, 0.001);
        float ang = atan(d.y, d.x) - C.w;
        float shafts = max(4.0, floor(count + 0.5));
        float r1 = 0.5 + 0.5 * sin(ang * shafts + sin(t * 0.45 + ang * 2.0) * 0.35);
        float r2 = 0.5 + 0.5 * sin(ang * (shafts * 0.5 + 1.0) - t * 0.3);
        float beamNoise = pow(r1 * 0.65 + r2 * 0.35, 2.2);
        // Gentle volumetric scattering envelope: translucent air shafts, no harsh whiteout core.
        float scatter = exp(-q * 1.55) * (1.0 - smoothstep(0.62, 1.0, q));
        float haze = exp(-q * 2.6) * 0.22;
        float pattern = mix(0.15, 1.0, beamNoise) * scatter + haze;
        if (style == 1) {
            // Angled window/spotlight shaft cone (downward by default, turned by C.w).
            vec2 bDir = rotate(vec2(0.0, -1.0), C.w);
            float align = dot(dir, bDir);
            float cone = smoothstep(0.35, 0.90, align);
            pattern = (mix(0.2, 1.0, pow(r1, 1.8)) * cone * scatter + exp(-q * 3.5) * 0.25) * 1.15;
        } else if (style == 2) {
            // Holy shafts with delicate drifting dust motes.
            vec2 dustUv = (frag - A.xy) / max(field * 0.065, 4.0) - vec2(0.0, t * 0.65);
            float dust = pow(valueNoise(dustUv), 3.0) * 0.45;
            pattern = pattern * (0.9 + dust) + exp(-q * 3.2) * 0.16;
        }
        float amt = clamp(strength, 0.0, 2.5);
        vec3 rayCol = mix(col, vec3(1.0), 0.18);
        acc.light += rayCol * lit * pattern * amt * (0.14 + halo * 0.24) * w;
    } else if (kind == 19) {
        // Sonar / 3D depth pulse: sweeps glowing rings across real world geometry using 3D distance reconstructed
        // from SceneDepth. Styles: 0 radar (crisp rings + echo trail), 1 scan (volumetric sweep + surface grid).
        float R = D.w;
        float focal = A.w * B.z / max(R, 0.01);
        vec2 lat = d / max(focal, 1.0) * fragDist;
        float dz = fragDist - B.z;
        float dist3 = length(vec3(lat, dz));
        int rings = int(clamp(floor(count + 0.5), 1.0, 8.0));
        float soft = 1.0 - smoothstep(0.72, 1.0, q);
        float hit = 0.0;
        float wake = 0.0;
        for (int i = 0; i < 8; i++) {
            if (i >= rings)
                break;
            float p = fract(t * 0.34 + float(i) / float(rings));
            float waveR = p * R;
            float env = (1.0 - p * 0.85) * smoothstep(0.0, 0.06, p);
            float ring3 = exp(-pow((dist3 - waveR) / (R * 0.055 + 0.07), 2.0)) * env;
            float trail3 = smoothstep(waveR - R * 0.28, waveR, dist3) * (1.0 - step(waveR, dist3)) * env;
            // Subtle screen-space fallback so a pulse in open sky still reads cleanly.
            float skyRing = exp(-pow((q - p) / 0.05, 2.0)) * env * 0.22;
            hit += ring3 + skyRing;
            wake += trail3;
        }
        if (style == 1) {
            float grid = 0.5 + 0.5 * sin(lat.x * 6.5 + t * 0.8) * sin(lat.y * 6.5 - t * 0.8);
            wake *= 0.45 + 0.85 * pow(grid, 2.0);
        }
        float centerPing = exp(-q * 9.0) * (0.5 + 0.5 * sin(t * TAU * 0.68));
        float amt = clamp(strength, 0.0, 2.5);
        vec3 cHot = mix(col, vec3(1.0), 0.35);
        acc.light += (cHot * hit * 1.15 + col * (wake * 0.35 + centerPing * 0.5)) * amt * (0.4 + halo * 0.7) * soft * w;
    } else if (kind == 20) {
        // Lens flare / anamorphic glow: occlusion-aware horizontal cinema streak, starburst spikes, and chromatic
        // ghost rings anchored to the hologram centre (fades cleanly when a block hides the centre).
        vec2 lo = CopyRect.xy + 0.5;
        vec2 hi = CopyRect.zw - 0.5;
        float cDist = sceneDistance(clamp(A.xy, lo, hi));
        float cVis = smoothstep(B.z - 1.1, B.z - 0.15, cDist);
        if (cVis > 0.001) {
            float soft = 1.0 - smoothstep(0.7, 1.0, q);
            vec2 rd = rotate(d, -C.w);
            float core = exp(-q * 7.5);
            float coreWide = exp(-q * 2.8) * 0.22;
            vec3 flare = mix(col, vec3(1.0), 0.35) * core * 0.65 + col * coreWide;
            if (style == 0) {
                // Cinema anamorphic horizontal streak.
                float bar = exp(-abs(rd.y) / (field * 0.018 + 1.2)) * exp(-abs(rd.x) / (field * 0.68 + 2.0));
                float barTight = exp(-abs(rd.y) / (field * 0.006 + 0.7)) * exp(-abs(rd.x) / (field * 0.45 + 2.0));
                flare += col * bar * 0.65 + vec3(1.0) * barTight * 0.42;
            } else {
                // Multi-point starburst spikes.
                float ang = atan(rd.y, rd.x);
                float sp6 = pow(abs(cos(ang * 3.0)), 26.0) * exp(-q * 1.8);
                float spCross = pow(abs(cos(ang * 2.0)), 36.0) * exp(-q * 2.4);
                flare += mix(col, vec3(1.0), 0.3) * (sp6 * 0.85 + spCross * 0.65);
            }
            // Chromatic bokeh ghosts along the streak axis.
            int ghosts = int(clamp(floor(count + 0.5), 2.0, 12.0));
            for (int i = 0; i < 12; i++) {
                if (i >= ghosts)
                    break;
                float fi = (float(i) + 0.5) / float(ghosts);
                float gx = (fi * 2.0 - 1.0) * field * 0.72;
                float gr = field * (0.045 + 0.055 * hash12(vec2(float(i), 2.3)));
                float gd = length(rd - vec2(gx, 0.0));
                float ring = exp(-pow((gd - gr) / (gr * 0.25 + 1.0), 2.0)) * 0.45
                        + smoothstep(gr, gr * 0.3, gd) * 0.16;
                vec3 gCol = 0.5 + 0.5 * cos(TAU * (fi * 0.85 + vec3(0.0, 0.33, 0.67)));
                flare += mix(col, gCol, 0.55) * ring * 0.38;
            }
            float amt = clamp(strength, 0.0, 2.5);
            acc.light += flare * cVis * soft * amt * (0.28 + halo * 0.45) * w;
        }
    } else if (kind == 21) {
        // Volumetric mist / fog pool: depth-softened swirling fog that fades gently where walls and floors intersect
        // the volume. Styles: 0 fog (thick mist), 1 embers (smoky veil + rising glowing ember sparks).
        float chord = max(2.0 * D.w * sqrt(max(1.0 - q * q, 0.0)), 0.15);
        float sphereM = D.w * sqrt(max(1.0 - q * q, 0.0));
        float depthIn = clamp((fragDist - (B.z - sphereM)) / chord, 0.0, 1.0);
        float soft = (1.0 - smoothstep(0.28, 1.0, q)) * smoothstep(0.0, 0.25, depthIn);
        float freq = 2.0 + count * 0.3;
        vec2 uv = d / field * freq;
        float n1 = valueNoise(uv + vec2(t * 0.28, -t * 0.14));
        float n2 = valueNoise(uv * 2.05 + vec2(-t * 0.22, -t * 0.31) + 7.3);
        float n3 = valueNoise(uv * 4.1 + vec2(t * 0.18, -t * 0.45) + 19.1);
        float fbm = n1 * 0.55 + n2 * 0.30 + n3 * 0.15;
        float dens = clamp((fbm * 0.95 + 0.18) * soft * clamp(strength, 0.0, 2.0), 0.0, 0.92);
        acc.keep = min(acc.keep, 1.0 - dens * (style == 1 ? 0.52 : 0.42) * w);
        vec3 mistCol = style == 1 ? mix(col * 0.45, vec3(0.18, 0.12, 0.10), 0.5) : col;
        acc.light += mistCol * dens * (0.48 + halo * 0.52) * w;
        if (style == 1) {
            // Rising glowing ember motes.
            vec2 eUv = d / max(field * 0.14, 6.0) - vec2(0.0, t * 1.15);
            vec2 ei = floor(eUv);
            vec2 ef = fract(eUv) - 0.5;
            float eh = hash12(ei + 13.7);
            if (eh > 0.55) {
                vec2 ep = vec2(sin(t * 2.4 + eh * TAU) * 0.25, (hash12(ei + 4.1) - 0.5) * 0.4);
                float ed = length(ef - ep);
                float spark = exp(-ed * ed * 55.0) * (0.6 + 0.4 * sin(t * 7.0 + eh * 40.0));
                vec3 emberCol = mix(col, vec3(1.0, 0.58, 0.16), 0.65);
                acc.light += emberCol * spark * soft * (0.6 + halo * 0.9) * clamp(strength, 0.0, 2.0) * w;
            }
        }
    } else if (kind == 22) {
        // Aurora / plasma curtains: shimmering multi-band ribbons with iridescent vertical colour ramps.
        // Styles: 0 curtain (northern-lights vertical curtains), 1 plasma (swirling energy filaments).
        float soft = 1.0 - smoothstep(0.55, 1.0, q);
        vec2 uv = d / field;
        int ribbons = int(clamp(floor(count + 0.5), 2.0, 10.0));
        vec3 sumCol = vec3(0.0);
        vec3 topCol = clamp(vec3(col.b * 0.85 + 0.25, col.r * 0.45 + 0.1, col.g * 0.85 + 0.3), 0.0, 1.0);
        for (int i = 0; i < 10; i++) {
            if (i >= ribbons)
                break;
            float fi = float(i);
            float baseY = (fi / float(ribbons) - 0.45) * 0.9;
            float wave = 0.22 * sin(uv.x * (2.6 + fi * 0.5) + t * (0.65 + fi * 0.12) + fi * 2.1)
                    + 0.09 * sin(uv.x * 6.2 - t * 0.9 + fi * 4.3);
            float dy = uv.y - (baseY + wave);
            float band;
            if (style == 0) {
                float rays = 0.55 + 0.45 * sin(uv.x * (22.0 + fi * 5.0) + t * 1.6 + fi * 3.7);
                band = exp(-max(dy, 0.0) * 4.2) * smoothstep(-0.09, 0.03, dy) * rays;
            } else {
                float wob = 0.65 + 0.35 * sin(uv.x * 14.0 - t * 3.0 + fi * 2.7);
                band = exp(-abs(dy) * 8.5) * wob;
            }
            vec3 rCol = mix(col, topCol, clamp(dy * 2.0 + 0.15, 0.0, 1.0));
            sumCol += rCol * band;
        }
        float amt = clamp(strength, 0.0, 2.5);
        acc.light += sumCol * (0.45 + halo * 0.55) * amt * soft * (0.9 / sqrt(float(ribbons))) * w;
    } else if (kind == 23) {
        // Cosmic window / parallax starfield: multi-layer twinkling stars and nebula clouds inside a circular portal
        // window, shifting with view parallax. Styles: 0 nebula (nebula + stars), 1 void (deep End-portal void).
        float inside = 1.0 - smoothstep(0.78, 0.95, q);
        float rim = exp(-pow((q - 0.87) / 0.055, 2.0));
        float amt = clamp(strength, 0.0, 1.5);
        acc.keep = min(acc.keep, 1.0 - inside * min(amt, 1.0) * (style == 1 ? 0.94 : 0.86) * w);
        vec2 par = (A.xy / ScreenSize - 0.5) * 1.5;
        vec2 baseUv = rotate(d / field, C.w * 0.25);
        float density = max(4.0, floor(count + 0.5));
        vec3 space = vec3(0.0);
        if (style == 0) {
            vec2 nuv = baseUv * 2.6 + par * 0.35 + vec2(t * 0.06, -t * 0.04);
            float n1 = valueNoise(nuv);
            float n2 = valueNoise(nuv * 2.2 + 5.7 - vec2(t * 0.08, 0.0));
            float neb = pow(clamp(n1 * 0.6 + n2 * 0.4, 0.0, 1.0), 1.8);
            vec3 nebCol = mix(col, vec3(col.b, col.r, col.g), n2);
            space += nebCol * neb * 0.55;
        }
        // Three parallax star layers at increasing depths.
        for (int l = 0; l < 3; l++) {
            float fl = float(l) + 1.0;
            vec2 suv = baseUv * (density * (0.45 + fl * 0.32)) + par * (0.25 * fl) + vec2(t * 0.04 * fl, fl * 11.3);
            vec2 si = floor(suv);
            vec2 sf = fract(suv) - 0.5;
            float h = hash12(si + fl * 37.0);
            if (h > 0.72) {
                vec2 off = (vec2(hash12(si + 3.1), hash12(si + 9.7)) - 0.5) * 0.65;
                float sd = length(sf - off);
                float tw = 0.6 + 0.4 * sin(t * (3.0 + h * 5.0) + h * TAU);
                float star = exp(-sd * sd * (70.0 + fl * 30.0)) * tw;
                vec3 sCol = mix(vec3(0.75, 0.88, 1.0), vec3(1.0, 0.9, 0.72), fract(h * 17.3));
                space += sCol * star * (1.15 - fl * 0.2);
            }
        }
        acc.light += (space * inside * amt + col * rim * halo * 0.95) * w;
    } else if (kind == 24) {
        // Kind 24: Iridescent bubble / thin-film aura sphere. Exact sphere depth math (like SHIELD) with rainbow
        // thin-film Fresnel interference, specular glint, glass refraction, and a glowing world contact seam.
        float R = D.w;
        float focal = A.w * B.z / max(R, 0.01);
        float nz = sqrt(max(1.0 - q * q, 0.0));
        vec2 lat = d / max(focal, 1.0) * fragDist;
        float dz = fragDist - B.z;
        float dist3 = length(vec3(lat, dz));
        float contact = exp(-pow((dist3 - R) / (R * 0.045 + 0.04), 2.0));
        float inside = 1.0 - smoothstep(0.975, 1.0, q);
        float lon = atan(d.x / field, nz) + t * 0.16;
        float lat2 = asin(clamp(d.y / field, -1.0, 1.0));
        float sheenScale = max(2.0, floor(count + 0.5)) * 0.45;
        float swirl = valueNoise(vec2(lon, lat2) * sheenScale + vec2(t * 0.24, -t * 0.18));
        float film = (1.0 - nz) * 1.9 + swirl * 1.15 + t * 0.16;
        vec3 irid = 0.5 + 0.5 * cos(TAU * (film + vec3(0.0, 0.33, 0.67)));
        vec3 tintIrid = mix(irid, col * (0.65 + 0.75 * irid), 0.35);
        float fresnel = pow(1.0 - nz, 2.4);
        vec3 N = vec3(d / field, nz);
        float spec = pow(max(dot(N, normalize(vec3(-0.42, 0.55, 0.72))), 0.0), 32.0);
        float body = style == 1
                ? (0.18 + 0.28 * pow(0.5 + 0.5 * sin(lat2 * sheenScale * 2.2 - t * 2.6 + swirl * 2.0), 3.0) + fresnel * 0.95)
                : (0.06 + fresnel * 0.9);
        float amt = clamp(strength, 0.0, 2.0);
        acc.light += (tintIrid * body * halo + vec3(1.0) * spec * 0.85) * inside * amt * w
                + mix(tintIrid, vec3(1.0), 0.45) * contact * halo * 1.05 * amt * w;
        acc.off += dir * pow(q, 3.0) * min(field * 0.02, 5.0) * amt * inside * w;
    } else if (kind == 25) {
        // Kind 25: Dimensional rift: a jagged glowing tear in space-time that pulls and splits the surrounding
        // picture and opens onto a swirling abyss. Styles: 0 tear (bright crack + sparks), 1 void (dark eldritch slit).
        float soft = 1.0 - smoothstep(0.82, 1.0, q);
        vec2 uv = rotate(d, -C.w) / field;
        float jags = 3.0 + count * 0.6;
        float jag = (valueNoise(vec2(uv.y * jags + 3.7, 2.1)) - 0.5) * 0.22
                + (valueNoise(vec2(uv.y * jags * 2.3, t * 0.45 + 9.3)) - 0.5) * 0.07;
        float taper = max(0.0, 1.0 - uv.y * uv.y * 1.45);
        float hw = (0.075 + 0.035 * sin(t * 2.4 + uv.y * 5.0)) * taper;
        float dx = abs(uv.x - jag);
        float inside = (1.0 - smoothstep(hw * 0.45, hw * 1.05, dx)) * smoothstep(0.0, 0.08, taper);
        float rim = exp(-abs(dx - hw) / (0.022 + 0.018 * taper)) * smoothstep(0.0, 0.12, taper);
        float outerGlow = exp(-max(dx - hw, 0.0) / (0.14 + 0.06 * taper)) * taper;
        float amt = clamp(strength, 0.0, 2.5);
        // Warp picture toward the crack and add chromatic split at the rim.
        vec2 pullDir = rotate(vec2(sign(uv.x - jag), 0.0), C.w);
        acc.off -= pullDir * outerGlow * min(field * 0.07, 22.0) * amt * soft * w;
        acc.chroma = max(acc.chroma, 0.025 * outerGlow * amt * soft * w);
        acc.keep = min(acc.keep, 1.0 - inside * min(amt, 1.0) * (style == 1 ? 0.96 : 0.85) * w);
        float abyss = valueNoise(uv * 7.5 + vec2(0.0, -t * 1.4)) * valueNoise(uv * 15.0 + vec2(t * 0.9, t * 0.7));
        vec3 coreCol = style == 1 ? col * abyss * 0.75 : mix(col, vec3(1.0), 0.45) * (0.45 + abyss * 1.4);
        vec3 rimCol = mix(col, vec3(1.0), 0.55);
        acc.light += (coreCol * inside + rimCol * rim * 1.35 + col * outerGlow * 0.35) * amt * (0.45 + halo * 0.65) * soft * w;
    } else if (kind == 26) {
        // Kind 26: Aether wisps: orbiting luminous arcane spirits with curved trails, or drifting fairy fireflies.
        // Styles: 0 wisps (tilted orbital trails), 1 fireflies (gentle wandering twinkling motes).
        float soft = 1.0 - smoothstep(0.78, 1.0, q);
        vec2 uv = rotate(d, -C.w) / field;
        int n = int(clamp(floor(count + 0.5), 3.0, 16.0));
        vec3 sumCol = vec3(0.0);
        vec3 altCol = clamp(vec3(col.b * 0.9 + 0.2, col.g * 0.95 + 0.1, col.r * 0.8 + 0.25), 0.0, 1.0);
        for (int i = 0; i < 16; i++) {
            if (i >= n)
                break;
            float fi = float(i);
            float h1 = hash12(vec2(fi, 1.7));
            float h2 = hash12(vec2(fi, 5.3));
            vec3 wCol = mix(col, altCol, h1);
            if (style == 0) {
                float orbitR = 0.25 + 0.52 * h1;
                float tilt = h2 * TAU;
                float spd = (0.75 + 0.75 * hash12(vec2(fi, 9.1))) * (mod(fi, 2.0) < 0.5 ? 1.0 : -1.0);
                float ph = h2 * TAU * 3.0;
                // Orb head + 4-step curved tail.
                for (int s = 0; s < 5; s++) {
                    float fs = float(s);
                    float a = t * spd + ph - fs * 0.16 * sign(spd);
                    vec2 op = rotate(vec2(cos(a) * orbitR, sin(a) * orbitR * (0.38 + 0.45 * h2)), tilt);
                    float distW = length(uv - op);
                    float rad = 0.042 * (1.0 - fs * 0.14);
                    float glow = exp(-distW * distW / max(rad * rad, 0.0002)) * (1.0 - fs * 0.18);
                    sumCol += mix(wCol, vec3(1.0), s == 0 ? 0.55 : 0.1) * glow;
                }
            } else {
                float ph = h1 * TAU * 4.0;
                vec2 fp = vec2(sin(t * (0.45 + h1 * 0.5) + ph) * 0.65, cos(t * (0.38 + h2 * 0.45) + ph * 1.3) * 0.62);
                float distF = length(uv - fp);
                float tw = 0.45 + 0.55 * sin(t * (3.0 + h2 * 4.0) + ph);
                float mote = (exp(-distF * distF / 0.0009) * 1.3 + exp(-distF / 0.065) * 0.35) * tw;
                sumCol += mix(wCol, vec3(1.0), 0.4) * mote;
            }
        }
        float amt = clamp(strength, 0.0, 2.5);
        acc.light += sumCol * amt * (0.45 + halo * 0.65) * soft * w;
    } else if (kind == 27) {
        // Kind 27: Arcane lightning: continuous crackling Tesla arcs snapping outward from a core, or braided
        // energy tethers whipping across the field. Styles: 0 tesla, 1 tether.
        float soft = 1.0 - smoothstep(0.78, 1.0, q);
        vec2 uv = rotate(d, -C.w) / field;
        int bolts = int(clamp(floor(count + 0.5), 2.0, 12.0));
        float stepT = floor(t * 14.0);
        float coreGlow = exp(-q * 6.5);
        float arcHot = 0.0;
        float arcHalo = 0.0;
        if (style == 0) {
            for (int i = 0; i < 12; i++) {
                if (i >= bolts)
                    break;
                float fi = float(i);
                float a = fi * TAU / float(bolts) + (hash12(vec2(fi, stepT)) - 0.5) * 0.42 + t * 0.35;
                vec2 buv = rotate(uv, -a);
                if (buv.x > -0.02 && buv.x < 0.95) {
                    float jag = (valueNoise(vec2(buv.x * 11.0, stepT * 1.7 + fi * 5.3)) - 0.5) * 0.24 * buv.x
                            + (valueNoise(vec2(buv.x * 27.0, stepT * 3.1 + fi * 9.7)) - 0.5) * 0.07;
                    float distB = abs(buv.y - jag);
                    float env = smoothstep(0.0, 0.08, buv.x) * (1.0 - smoothstep(0.65, 0.95, buv.x));
                    arcHot += exp(-pow(distB / 0.011, 2.0)) * env;
                    arcHalo += exp(-distB / 0.048) * env * 0.5;
                }
            }
        } else {
            for (int i = 0; i < 12; i++) {
                if (i >= bolts)
                    break;
                float fi = float(i);
                float env = max(0.0, 1.0 - uv.x * uv.x * 1.25);
                float wave = sin(uv.x * 5.0 + t * 4.0 + fi * TAU / float(bolts)) * 0.22 * env;
                float jag = (valueNoise(vec2(uv.x * 12.0 + fi * 4.0, stepT * 1.9 + fi)) - 0.5) * 0.16 * env;
                float distB = abs(uv.y - (wave + jag));
                arcHot += exp(-pow(distB / 0.010, 2.0)) * env;
                arcHalo += exp(-distB / 0.042) * env * 0.45;
            }
        }
        float amt = clamp(strength, 0.0, 2.5);
        vec3 lightning = vec3(1.0) * (arcHot * 1.15 + coreGlow * (style == 0 ? 0.9 : 0.3))
                + col * (arcHalo * 0.85 + coreGlow * (style == 0 ? 0.8 : 0.25));
        acc.light += lightning * amt * (0.45 + halo * 0.65) * soft * w;
    } else if (kind == 28) {
        // Kind 28: Mana convergence: inward-spiralling luminous mana streams (ritual channeling) or breathing
        // arcane lotus mandala bloom. Styles: 0 vortex, 1 bloom.
        float soft = 1.0 - smoothstep(0.68, 1.0, q);
        float arms = max(3.0, floor(count + 0.5));
        float ang = atan(d.y, d.x) - C.w;
        float core = exp(-q * 5.5);
        vec3 secCol = clamp(vec3(col.b * 0.9 + 0.2, col.r * 0.5 + 0.15, col.g * 0.9 + 0.25), 0.0, 1.0);
        vec3 mana;
        if (style == 0) {
            float sp1 = 0.5 + 0.5 * sin(ang * arms + q * 7.5 + t * 3.0);
            float sp2 = 0.5 + 0.5 * sin(ang * arms * 0.5 - q * 5.0 + t * 2.2);
            float streams = pow(sp1, 3.2) * (0.65 + 0.35 * sp2);
            // Inward-rushing sparkling mana pulses along the streams.
            float rush = pow(0.5 + 0.5 * sin(q * 18.0 + t * 6.0 + ang * arms), 4.0) * pow(sp1, 2.0);
            mana = mix(col, secCol, q) * streams * 0.85 + mix(col, vec3(1.0), 0.5) * (rush * 0.7 + core * 1.15);
            acc.off -= dir * streams * min(field * 0.012, 4.0) * clamp(strength, 0.0, 2.0) * soft * w;
        } else {
            float breathe = 0.82 + 0.18 * sin(t * 2.2);
            float petals1 = pow(0.5 + 0.5 * cos(ang * arms + sin(q * 6.0 - t * 1.8) * 0.45), 2.8);
            float petals2 = pow(0.5 + 0.5 * cos(ang * arms + 3.14159 / arms - t * 0.6), 3.6);
            float ring = exp(-pow((q - 0.52 * breathe) / 0.22, 2.0));
            mana = col * petals1 * ring * 0.95 + secCol * petals2 * (1.0 - q * 0.5) * 0.75
                    + mix(col, vec3(1.0), 0.55) * core * 1.1;
        }
        float amt = clamp(strength, 0.0, 2.5);
        acc.light += mana * amt * (0.45 + halo * 0.65) * soft * w;
    } else if (kind == 29) {
        // Kind 29: Arcane gyros (3D): true 3D tilted rotating gyroscope / armillary rings analytically intersected
        // in view space and depth-clipped against real Minecraft blocks (fragDist).
        float R = D.w;
        float focal = A.w * B.z / max(R, 0.01);
        vec3 ro = vec3(0.0, 0.0, -B.z); // ray origin in effect-centred 3D space
        vec3 rd = normalize(vec3(d / max(focal, 1.0), 1.0));
        float maxT = fragDist / max(rd.z, 0.05); // real world depth along this ray
        int rings = int(clamp(floor(count + 0.5), 2.0, 6.0));
        vec3 sumCol = vec3(0.0);
        vec3 altCol = mix(col, vec3(col.b, col.g * 0.9, col.r) + 0.25, 0.45);
        for (int i = 0; i < 6; i++) {
            if (i >= rings)
                break;
            float fi = float(i);
            float rad = R * (0.42 + 0.50 * (fi / max(float(rings - 1), 1.0)));
            // Distinct 3D plane normal for each rotating gyro ring.
            vec3 n = vec3(0.0, 1.0, 0.0);
            n = rot3X(n, t * (0.55 + fi * 0.17) * (mod(fi, 2.0) < 0.5 ? 1.0 : -1.0) + fi * 0.95);
            n = rot3Y(n, t * (0.38 - fi * 0.11) + C.w + fi * 1.3);
            n = rot3Z(n, fi * 0.65 + (style == 1 ? 0.35 : 0.0));
            float denom = dot(rd, n);
            if (abs(denom) > 0.02) {
                float th = -dot(ro, n) / denom;
                if (th > 0.1 && th < maxT) {
                    vec3 hit = ro + rd * th;
                    float hr = length(hit);
                    float bandW = R * (style == 1 ? 0.055 : 0.042);
                    float ring = exp(-pow((hr - rad) / max(bandW, 0.02), 2.0));
                    if (ring > 0.005) {
                        // Project hit into the ring's local tangent frame for animated ticks/runes.
                        vec3 u = normalize(abs(n.y) < 0.9 ? cross(n, vec3(0.0, 1.0, 0.0)) : cross(n, vec3(1.0, 0.0, 0.0)));
                        vec3 v = cross(n, u);
                        float ang = atan(dot(hit, v), dot(hit, u)) + t * (0.9 + fi * 0.25);
                        float ticks = style == 1
                                ? (0.65 + 0.35 * smoothstep(0.1, 0.6, sin(ang * 24.0)))
                                : (0.75 + 0.25 * sin(ang * 12.0));
                        // Depth shading: nearer half of the 3D ring is brighter, farther half slightly softer.
                        float depthFade = clamp(1.15 - (hit.z / max(R, 0.1)) * 0.32, 0.45, 1.35);
                        vec3 rCol = mix(col, altCol, fi / max(float(rings - 1), 1.0));
                        sumCol += mix(rCol, vec3(1.0), ring * 0.35) * ring * ticks * depthFade;
                    }
                }
            }
        }
        // True 3D glowing central orb core.
        float bCore = dot(ro, rd);
        float cCore = dot(ro, ro) - (R * 0.16) * (R * 0.16);
        float disc = bCore * bCore - cCore;
        if (disc > 0.0) {
            float tCore = -bCore - sqrt(disc);
            if (tCore > 0.1 && tCore < maxT) {
                vec3 pCore = normalize(ro + rd * tCore);
                float fres = pow(1.0 - max(dot(pCore, -rd), 0.0), 1.8);
                sumCol += mix(col, vec3(1.0), 0.55) * (0.65 + fres * 0.85);
            }
        }
        float soft = 1.0 - smoothstep(0.92, 1.0, q);
        float amt = clamp(strength, 0.0, 2.5);
        acc.light += sumCol * amt * (0.45 + halo * 0.65) * soft * w;
    } else if (kind == 30) {
        // Kind 30: Energy sphere (3D): true 3D volumetric raymarched plasma orb or faceted crystal sphere with
        // exact sphere depth test and 3D world contact seam (exactSphere = true).
        float R = D.w;
        float focal = A.w * B.z / max(R, 0.01);
        float nz = sqrt(max(1.0 - q * q, 0.0));
        vec2 lat = d / max(focal, 1.0) * fragDist;
        float dz = fragDist - B.z;
        float dist3 = length(vec3(lat, dz));
        float contact = exp(-pow((dist3 - R) / (R * 0.045 + 0.04), 2.0));
        float inside = 1.0 - smoothstep(0.975, 1.0, q);
        vec3 ro = vec3(0.0, 0.0, -B.z);
        vec3 rd = normalize(vec3(d / max(focal, 1.0), 1.0));
        float maxT = fragDist / max(rd.z, 0.05);
        float b = dot(ro, rd);
        float c2 = dot(ro, ro) - R * R;
        float disc = max(b * b - c2, 0.0);
        float t0 = max(-b - sqrt(disc), 0.05);
        float t1 = min(-b + sqrt(disc), maxT);
        vec3 vol = vec3(0.0);
        if (t1 > t0) {
            float detail = 2.0 + count * 0.35;
            float jit = hash12(frag);
            int steps = 10;
            float dt = (t1 - t0) / float(steps);
            vec3 secCol = clamp(vec3(col.b * 0.85 + 0.25, col.r * 0.45 + 0.1, col.g * 0.9 + 0.2), 0.0, 1.0);
            for (int i = 0; i < 10; i++) {
                float tm = t0 + (float(i) + jit) * dt;
                vec3 p = (ro + rd * tm) / max(R, 0.01);
                p = rot3Y(p, t * 0.55 + C.w);
                p = rot3X(p, t * 0.28);
                float pr = length(p);
                float dens;
                if (style == 0) {
                    // Swirling volumetric 3D plasma tendrils.
                    float n = noise3D(p * detail + vec3(0.0, -t * 0.7, t * 0.45));
                    float n2 = noise3D(p * detail * 2.1 - vec3(t * 0.5, 0.0, 0.0));
                    dens = pow(clamp(n * 0.65 + n2 * 0.35, 0.0, 1.0), 2.2) * (1.0 - pr * pr)
                            + exp(-pr * 4.2) * 0.55;
                } else {
                    // Faceted 3D rotating octahedron crystal core suspended inside the orb.
                    float oct = abs(p.x) + abs(p.y) + abs(p.z);
                    float shellC = exp(-pow((oct - 0.68) / 0.08, 2.0)) * 0.9;
                    float coreC = smoothstep(0.68, 0.15, oct) * 0.35;
                    dens = shellC + coreC;
                }
                vol += mix(col, secCol, clamp(pr, 0.0, 1.0)) * dens * (dt / max(R, 0.1));
            }
        }
        float fres = pow(1.0 - nz, 2.8);
        vec3 N = vec3(d / field, nz);
        float spec = pow(max(dot(N, normalize(vec3(-0.4, 0.55, 0.73))), 0.0), 30.0);
        float amt = clamp(strength, 0.0, 2.2);
        acc.light += (vol * 1.45 + col * fres * 0.85 + vec3(1.0) * spec * 0.7) * halo * inside * amt * w
                + mix(col, vec3(1.0), 0.5) * contact * halo * 1.15 * amt * w;
        acc.off += dir * pow(q, 3.5) * min(field * 0.018, 4.5) * amt * inside * w;
    } else if (kind == 31) {
        // Kind 31: Magic helix (3D): true 3D volumetric spiraling energy strands (DNA) or arcane tornado funnel,
        // raymarched through the 3D cylinder and clipped cleanly against real Minecraft blocks (fragDist).
        float R = D.w;
        float focal = A.w * B.z / max(R, 0.01);
        vec3 ro = vec3(0.0, 0.0, -B.z);
        vec3 rd = normalize(vec3(d / max(focal, 1.0), 1.0));
        float maxT = fragDist / max(rd.z, 0.05);
        // Ray-sphere bounding volume of radius R for fast raymarch bounds.
        float b = dot(ro, rd);
        float c2 = dot(ro, ro) - R * R;
        float disc = b * b - c2;
        if (disc > 0.0) {
            float t0 = max(-b - sqrt(disc), 0.05);
            float t1 = min(-b + sqrt(disc), maxT);
            if (t1 > t0) {
                float strands = max(2.0, floor(count + 0.5));
                float jit = hash12(frag);
                int steps = 14;
                float dt = (t1 - t0) / float(steps);
                vec3 sumCol = vec3(0.0);
                vec3 altCol = clamp(vec3(col.b * 0.9 + 0.2, col.g * 0.65 + 0.1, col.r * 0.9 + 0.25), 0.0, 1.0);
                for (int i = 0; i < 14; i++) {
                    float tm = t0 + (float(i) + jit) * dt;
                    vec3 p = (ro + rd * tm) / max(R, 0.01);
                    p = rot3Z(p, C.w);
                    float y = p.y; // -1..1 vertical axis
                    float pr = length(p.xz);
                    float ang = atan(p.z, p.x);
                    float yFade = 1.0 - smoothstep(0.65, 0.98, abs(y));
                    if (style == 0) {
                        // True 3D double/multi helix with glowing energy rungs.
                        float targetR = 0.52;
                        float twist = ang * strands - y * 5.2 - t * 2.4;
                        float strand = exp(-pow((pr - targetR) / 0.11, 2.0)) * pow(0.5 + 0.5 * cos(twist), 5.0);
                        float rung = exp(-pow(sin(y * 12.0 + t * 1.8) / 0.18, 2.0)) * step(pr, targetR)
                                * (1.0 - smoothstep(0.0, 0.12, abs(sin(ang - y * 2.6 - t * 1.2))));
                        vec3 hCol = mix(col, altCol, 0.5 + 0.5 * sin(ang + y * 2.0));
                        sumCol += (hCol * strand * 1.3 + mix(col, vec3(1.0), 0.45) * rung * 0.45) * yFade * (dt / max(R, 0.1));
                    } else {
                        // Swirling 3D arcane tornado funnel (narrow at bottom, wide at top).
                        float funnelR = mix(0.16, 0.78, clamp(y * 0.5 + 0.5, 0.0, 1.0));
                        float swirl = 0.5 + 0.5 * sin(ang * strands - y * 7.5 - t * 4.2 + noise3D(p * 3.0) * 2.0);
                        float shell = exp(-pow((pr - funnelR) / 0.14, 2.0)) * (0.35 + 0.65 * pow(swirl, 2.2));
                        sumCol += mix(col, altCol, clamp(y * 0.5 + 0.5, 0.0, 1.0)) * shell * yFade * (dt / max(R, 0.1));
                    }
                }
                float amt = clamp(strength, 0.0, 2.5);
                acc.light += sumCol * 1.75 * amt * (0.45 + halo * 0.65) * w;
            }
        }
    } else if (kind == 32) {
        // Kind 32: 4D Tesseract / Sacred Prism (3D): real 4D-rotating hypercube (16 vertices, 32 edges) or nested
        // 3D sacred octahedron prism projected into 3D screen space with glowing neon edges and depth shading.
        float R = D.w;
        float focal = A.w * B.z / max(R, 0.01);
        float soft = 1.0 - smoothstep(0.92, 1.0, q);
        float aw = t * 0.65 + C.w;
        float ax = t * 0.42;
        float ay = t * 0.55;
        float cw = cos(aw), sw = sin(aw);
        float edgeGlow = 0.0;
        float nodeGlow = 0.0;
        vec3 edgeTint = vec3(0.0);
        vec3 altCol = clamp(vec3(col.b * 0.85 + 0.2, col.g * 0.8 + 0.15, col.r * 0.9 + 0.2), 0.0, 1.0);
        if (style == 0) {
            // 4D hypercube: iterate over 4 axis directions x 8 parallel edges = 32 edges.
            float persp4 = 1.85 + 0.15 * clamp(count, 2.0, 6.0);
            for (int axis = 0; axis < 4; axis++) {
                for (int e = 0; e < 8; e++) {
                    float b0 = (mod(float(e), 2.0) < 0.5) ? -1.0 : 1.0;
                    float b1 = (mod(floor(float(e) * 0.5), 2.0) < 0.5) ? -1.0 : 1.0;
                    float b2 = (floor(float(e) * 0.25) < 0.5) ? -1.0 : 1.0;
                    vec4 vA, vB;
                    if (axis == 0) { vA = vec4(-1.0, b0, b1, b2); vB = vec4(1.0, b0, b1, b2); }
                    else if (axis == 1) { vA = vec4(b0, -1.0, b1, b2); vB = vec4(b0, 1.0, b1, b2); }
                    else if (axis == 2) { vA = vec4(b0, b1, -1.0, b2); vB = vec4(b0, b1, 1.0, b2); }
                    else { vA = vec4(b0, b1, b2, -1.0); vB = vec4(b0, b1, b2, 1.0); }
                    // 4D rotation in XW and ZW planes.
                    vec4 rA = vec4(vA.x * cw - vA.w * sw, vA.y, vA.z, vA.x * sw + vA.w * cw);
                    vec4 rB = vec4(vB.x * cw - vB.w * sw, vB.y, vB.z, vB.x * sw + vB.w * cw);
                    // Project 4D -> 3D, then 3D rotate.
                    vec3 pA = rot3X(rot3Y(rA.xyz / (persp4 - rA.w * 0.65), ay), ax) * (R * 0.68);
                    vec3 pB = rot3X(rot3Y(rB.xyz / (persp4 - rB.w * 0.65), ay), ax) * (R * 0.68);
                    float zA = B.z + pA.z;
                    float zB = B.z + pB.z;
                    if (zA > 0.2 && zB > 0.2 && min(zA, zB) < fragDist + 0.15) {
                        vec2 sA = pA.xy * (focal / zA);
                        vec2 sB = pB.xy * (focal / zB);
                        float sd = segDist2D(d, sA, sB);
                        float lw = max(1.2, field * 0.011);
                        float gLine = exp(-pow(sd / lw, 2.0)) * 0.85 + exp(-sd / (lw * 3.5)) * 0.22;
                        float dShade = clamp(1.15 - ((pA.z + pB.z) * 0.5 / max(R, 0.1)) * 0.35, 0.45, 1.3);
                        edgeTint += mix(col, altCol, axis == 3 ? 0.8 : 0.2) * gLine * dShade;
                        if (axis == 0) {
                            float nA = exp(-pow(length(d - sA) / (lw * 2.4), 2.0));
                            float nB = exp(-pow(length(d - sB) / (lw * 2.4), 2.0));
                            nodeGlow += (nA + nB) * dShade;
                        }
                    }
                }
            }
        } else {
            // Nested counter-rotating 3D sacred octahedron prisms.
            vec3 verts[6];
            verts[0] = vec3(1.0, 0.0, 0.0); verts[1] = vec3(-1.0, 0.0, 0.0);
            verts[2] = vec3(0.0, 1.0, 0.0); verts[3] = vec3(0.0, -1.0, 0.0);
            verts[4] = vec3(0.0, 0.0, 1.0); verts[5] = vec3(0.0, 0.0, -1.0);
            for (int shell = 0; shell < 2; shell++) {
                float sc = shell == 0 ? 0.78 : 0.42;
                float dirS = shell == 0 ? 1.0 : -1.4;
                for (int i = 0; i < 6; i++) {
                    vec3 pA = rot3X(rot3Y(verts[i], ay * dirS + C.w), ax * dirS) * (R * sc);
                    float zA = B.z + pA.z;
                    vec2 sA = pA.xy * (focal / max(zA, 0.2));
                    if (zA > 0.2 && zA < fragDist + 0.15)
                        nodeGlow += exp(-pow(length(d - sA) / max(2.2, field * 0.025), 2.0)) * 0.8;
                    for (int j = i + 1; j < 6; j++) {
                        // Skip opposite pairs (0-1, 2-3, 4-5).
                        if ((i / 2) == (j / 2))
                            continue;
                        vec3 pB = rot3X(rot3Y(verts[j], ay * dirS + C.w), ax * dirS) * (R * sc);
                        float zB = B.z + pB.z;
                        if (zA > 0.2 && zB > 0.2 && min(zA, zB) < fragDist + 0.15) {
                            vec2 sB = pB.xy * (focal / zB);
                            float sd = segDist2D(d, sA, sB);
                            float lw = max(1.3, field * 0.012);
                            float gLine = exp(-pow(sd / lw, 2.0)) * 0.9 + exp(-sd / (lw * 3.5)) * 0.25;
                            edgeTint += (shell == 0 ? col : altCol) * gLine;
                        }
                    }
                }
            }
        }
        float amt = clamp(strength, 0.0, 2.5);
        acc.light += (edgeTint + vec3(1.0) * nodeGlow * 0.55) * amt * (0.45 + halo * 0.65) * soft * w;
    } else if (kind == 33) {
        // Kind 33: Eldritch portal (Doctor Strange MCU):
        // Style 0 = portal: blazing orange-gold sling-ring rim with real discrete tangential ballistic sparks & gravity.
        // Style 1 = mandala: razor-crisp golden Eldritch Tao shield (concentric rings, crisp rune glyphs, nested squares,
        // satellite mini-mandalas, and crisp falling embers).
        float soft = 1.0 - smoothstep(0.95, 1.0, q);
        float ang = atan(d.y, d.x) - C.w;
        vec2 uv = rotate(d, -C.w) / field;
        // Pixel-calibrated crisp line width (~1.5 px core, ~4.5 px tight fiery bloom).
        float px = 1.0 / max(field, 16.0);
        float lw = max(0.0028, px * 1.45);
        vec3 whiteHot = vec3(1.0, 0.97, 0.85);
        vec3 hotCol = mix(col, whiteHot, 0.65);
        vec3 deepCol = vec3(col.r, col.g * 0.30, col.b * 0.08);
        float amt = clamp(strength, 0.0, 2.5);
        if (style == 0) {
            // Sling-ring portal: crisp blazing perimeter at q = 0.64 + 48 real discrete tangential ballistic sparks!
            float ringR = 0.64;
            float dr = q - ringR;
            // Thin fiery braided ring core (crisp, not blurry) + subtle warm ring halo.
            float wob = (valueNoise(vec2(ang * 14.0 + t * 5.0, t * 2.0)) - 0.5) * 0.012;
            float ringCore = exp(-pow((dr + wob) / (lw * 3.5), 2.0));
            float ringBright = exp(-pow((dr + wob * 0.5) / (lw * 1.4), 2.0));
            float ringHalo = exp(-abs(dr) / 0.065) * 0.32;
            // Subtle tangential fiery wisps right at the rim.
            float spiralA = ang - max(dr, 0.0) * 4.5 + t * 3.0;
            float wispMask = smoothstep(-0.02, 0.015, dr) * (1.0 - smoothstep(0.03, 0.16, dr));
            float wisps = pow(valueNoise(vec2(spiralA * 22.0, q * 18.0 - t * 6.0)), 4.0) * wispMask * 0.85;
            // Real discrete tangential ballistic sparks launching off the spinning ring with gravity!
            int nSparks = int(clamp(20.0 + count * 3.0, 24.0, 48.0));
            vec3 sparkSum = vec3(0.0);
            for (int i = 0; i < 48; i++) {
                if (i >= nSparks)
                    break;
                float fi = float(i);
                float h1 = hash12(vec2(fi, 1.3));
                float h2 = hash12(vec2(fi, 7.9));
                float h3 = hash12(vec2(fi, 13.7));
                float spd = 0.75 + 0.85 * h1;
                float age = fract(t * spd + h2);
                float gen = floor(t * spd + h2);
                float launchA = hash12(vec2(fi, gen * 3.1 + 2.7)) * TAU;
                vec2 p0 = vec2(cos(launchA), sin(launchA)) * (ringR + (h3 - 0.5) * 0.03);
                // Tangential launch velocity + slight outward spray + downward gravity arc!
                vec2 tang = vec2(-sin(launchA), cos(launchA));
                vec2 outD = vec2(cos(launchA), sin(launchA));
                vec2 vel = tang * (0.48 + 0.55 * h3) + outD * (0.14 + 0.25 * h1);
                vec2 grav = vec2(0.0, -0.55);
                vec2 pos = p0 + vel * age + 0.5 * grav * age * age;
                float dtS = 0.045 + 0.035 * h1;
                float agePrev = max(age - dtS, 0.0);
                vec2 posPrev = p0 + vel * agePrev + 0.5 * grav * agePrev * agePrev;
                float sd = segDist2D(uv, pos, posPrev);
                float lifeFade = (1.0 - age) * smoothstep(0.0, 0.05, age);
                float coreS = exp(-pow(sd / (lw * 1.15), 2.0));
                float glowS = exp(-sd / (lw * 3.8)) * 0.35;
                // Sparks cool from white-hot -> gold -> deep ember orange over their lifetime.
                vec3 sCol = mix(whiteHot, mix(col, deepCol, age), smoothstep(0.0, 0.75, age));
                sparkSum += sCol * (coreS * 1.6 + glowS) * lifeFade;
            }
            // Subtle warm inner heat shimmer inside the portal opening.
            float insideP = 1.0 - smoothstep(ringR - 0.03, ringR, q);
            acc.off += vec2(sin(uv.y * 14.0 + t * 5.0), cos(uv.x * 14.0 - t * 4.0)) * min(field * 0.008, 3.0) * insideP * amt * w;
            vec3 portal = whiteHot * ringBright * 0.85 + hotCol * ringCore * 0.85 + col * (ringHalo + wisps)
                    + sparkSum + deepCol * insideP * 0.05;
            acc.light += portal * amt * (0.45 + halo * 0.65) * soft * w;
        } else {
            // Razor-crisp Doctor Strange Eldritch Tao Mandala shield (calibrated to ~1.5 px lines + tight fiery bloom).
            float a1 = -t * 0.35;
            float a2 = t * 0.48;
            float coreW = lw * 1.25;
            float bloomW = lw * 4.2;
            // Concentric razor-crisp rings.
            float dR = min(min(abs(q - 0.88), abs(q - 0.855)), min(abs(q - 0.72), min(abs(q - 0.52), abs(q - 0.24))));
            float rings = exp(-pow(dR / coreW, 2.0)) * 1.25 + exp(-dR / bloomW) * 0.30;
            // Crisp geometric Eldritch rune glyphs between 0.745 and 0.835.
            float runeGlow = 0.0;
            if (q > 0.735 && q < 0.845) {
                float cells = 28.0;
                float aRune = mod(ang - a2 + TAU * 10.0, TAU);
                float cellId = floor(aRune / (TAU / cells));
                float u = fract(aRune / (TAU / cells)) - 0.5; // -0.5..0.5 along arc
                float v = (q - 0.79) / 0.045; // -1..1 radially
                float h = hash12(vec2(cellId, 4.7));
                float h2 = hash12(vec2(cellId, 9.1));
                // Build a crisp multi-stroke angular glyph per cell (vertical stem + crossbars/diagonals).
                float dg = 1.0;
                if (h > 0.15) {
                    dg = min(dg, segDist2D(vec2(u, v), vec2(-0.22, -0.65), vec2(-0.22, 0.65)));
                    if (h2 > 0.35)
                        dg = min(dg, segDist2D(vec2(u, v), vec2(-0.22, 0.55), vec2(0.28, 0.55)));
                    if (h > 0.45)
                        dg = min(dg, segDist2D(vec2(u, v), vec2(-0.22, 0.0), vec2(0.22, -0.55)));
                    if (h2 < 0.65)
                        dg = min(dg, segDist2D(vec2(u, v), vec2(0.24, -0.6), vec2(0.24, 0.25)));
                    float rLw = max(0.045, lw * 22.0);
                    runeGlow = exp(-pow(dg / rLw, 2.0)) * 1.1 + exp(-dg / (rLw * 3.0)) * 0.25;
                }
            }
            // Razor-crisp nested rotating squares (8-pointed Eldritch star) + inner geometric lattice.
            vec2 sq1 = abs(rotate(uv, a1));
            vec2 sq2 = abs(rotate(uv, a1 + 0.785398));
            vec2 sq3 = abs(rotate(uv, a2));
            float dSq = min(abs(max(sq1.x, sq1.y) - 0.51), abs(max(sq2.x, sq2.y) - 0.51));
            dSq = min(dSq, abs(max(sq3.x, sq3.y) - 0.35));
            // Inner crossed chord lines inside the central circle (q < 0.24, like reference image 4!).
            float dChord = 1.0;
            if (q < 0.24) {
                vec2 ci = rotate(uv, a1 * 1.5);
                dChord = min(min(abs(ci.x - 0.08), abs(ci.x + 0.08)), min(abs(ci.y - 0.08), abs(ci.y + 0.08)));
            }
            float geomD = min(dSq, dChord);
            float geom = exp(-pow(geomD / coreW, 2.0)) * 1.2 + exp(-geomD / bloomW) * 0.28;
            // Razor-crisp satellite mini-mandala discs at outer vertices (like reference image 1!).
            int sats = int(clamp(floor(count + 0.5), 3.0, 8.0));
            float satGlow = 0.0;
            for (int i = 0; i < 8; i++) {
                if (i >= sats)
                    break;
                float sa = float(i) * TAU / float(sats) + t * 0.30;
                vec2 sc = vec2(cos(sa), sin(sa)) * 0.72;
                vec2 suv = uv - sc;
                float sd = length(suv);
                if (sd < 0.14) {
                    vec2 ssq = abs(rotate(suv, -t * 0.8));
                    float ds = min(min(abs(sd - 0.105), abs(sd - 0.062)), abs(max(ssq.x, ssq.y) - 0.062));
                    satGlow += exp(-pow(ds / (coreW * 0.9), 2.0)) * 1.05 + exp(-ds / (bloomW * 0.8)) * 0.22;
                }
            }
            // Crisp falling embers dripping off the bottom of the shield (like reference image 4!).
            vec3 emberSum = vec3(0.0);
            for (int i = 0; i < 16; i++) {
                float fi = float(i);
                float h1 = hash12(vec2(fi, 3.3));
                float h2 = hash12(vec2(fi, 8.7));
                float age = fract(t * (0.65 + 0.55 * h1) + h2);
                float ex = (h1 - 0.5) * 1.25;
                float ey0 = -sqrt(max(0.75 - ex * ex, 0.02)) * 0.65;
                vec2 ep = vec2(ex + sin(age * 6.0 + fi) * 0.03, ey0 - age * 0.35 - 0.35 * age * age);
                vec2 epPrev = ep + vec2(0.0, 0.045);
                float ed = segDist2D(uv, ep, epPrev);
                float lf = (1.0 - age) * smoothstep(0.0, 0.08, age);
                emberSum += mix(hotCol, deepCol, age) * exp(-pow(ed / (lw * 1.2), 2.0)) * 1.4 * lf;
            }
            float lineSum = rings + runeGlow + geom + satGlow;
            vec3 shield = mix(col, whiteHot, clamp(lineSum * 0.42, 0.0, 0.85)) * lineSum
                    + deepCol * exp(-abs(q - 0.79) / 0.12) * 0.22 + emberSum;
            acc.light += shield * amt * (0.45 + halo * 0.65) * soft * w;
        }
    } else {
        // Kind 34: Sparks: standalone crisp discrete ballistic sparks with velocity-stretched tails and gravity.
        // Styles: 0 fountain (upward/outward burst), 1 shower (falling spark cascade), 2 swirl (spinning pinwheel).
        float soft = 1.0 - smoothstep(0.90, 1.0, q);
        vec2 uv = rotate(d, -C.w) / field;
        float px = 1.0 / max(field, 16.0);
        float lw = max(0.0028, px * 1.45);
        vec3 whiteHot = vec3(1.0, 0.97, 0.85);
        vec3 deepCol = vec3(col.r, col.g * 0.30, col.b * 0.08);
        int nSparks = int(clamp(floor(count + 0.5), 12.0, 48.0));
        vec3 sparkSum = vec3(0.0);
        for (int i = 0; i < 48; i++) {
            if (i >= nSparks)
                break;
            float fi = float(i);
            float h1 = hash12(vec2(fi, 2.1));
            float h2 = hash12(vec2(fi, 6.7));
            float h3 = hash12(vec2(fi, 11.3));
            float spd = 0.65 + 0.75 * h1;
            float age = fract(t * spd + h2);
            float gen = floor(t * spd + h2);
            float r1 = hash12(vec2(fi, gen * 5.3 + 1.1));
            float r2 = hash12(vec2(fi, gen * 7.7 + 4.9));
            vec2 p0, vel, grav;
            if (style == 0) {
                // Fountain: erupts upward and outward from the centre, arcing down under gravity.
                p0 = (vec2(r1, r2) - 0.5) * 0.08;
                float a = 1.5708 + (r1 - 0.5) * 1.75;
                float vMag = 0.75 + 0.85 * r2;
                vel = vec2(cos(a), sin(a)) * vMag;
                grav = vec2(0.0, -1.65);
            } else if (style == 1) {
                // Shower: cascading sparks raining down with gentle horizontal drift.
                p0 = vec2((r1 - 0.5) * 1.15, 0.72 + (r2 - 0.5) * 0.25);
                vel = vec2((r2 - 0.5) * 0.45, -0.35 - 0.45 * h3);
                grav = vec2(sin(t * 1.5 + fi) * 0.15, -1.25);
            } else {
                // Swirl: spinning Catherine-wheel pinwheel flinging tangential sparks outward.
                float spinA = (t - age / spd) * 4.5 + r1 * TAU;
                p0 = vec2(cos(spinA), sin(spinA)) * 0.16;
                vec2 tang = vec2(-sin(spinA), cos(spinA));
                vec2 outD = vec2(cos(spinA), sin(spinA));
                vel = tang * (0.7 + 0.65 * r2) + outD * (0.25 + 0.3 * h3);
                grav = vec2(0.0, -0.65);
            }
            vec2 pos = p0 + vel * age + 0.5 * grav * age * age;
            float dtS = 0.048 + 0.032 * h1;
            float agePrev = max(age - dtS, 0.0);
            vec2 posPrev = p0 + vel * agePrev + 0.5 * grav * agePrev * agePrev;
            float sd = segDist2D(uv, pos, posPrev);
            float lifeFade = (1.0 - age) * smoothstep(0.0, 0.04, age);
            float coreS = exp(-pow(sd / (lw * 1.15), 2.0));
            float glowS = exp(-sd / (lw * 4.0)) * 0.38;
            vec3 sCol = mix(whiteHot, mix(col, deepCol, age), smoothstep(0.0, 0.72, age));
            sparkSum += sCol * (coreS * 1.65 + glowS) * lifeFade;
        }
        float originGlow = style == 1 ? 0.0 : exp(-q * 8.0) * 0.35;
        float amt = clamp(strength, 0.0, 2.5);
        acc.light += (sparkSum + col * originGlow) * amt * (0.45 + halo * 0.65) * soft * w;
    }
}

float godrayVisibility(ivec2 pixel, int slot, float depth, float bias) {
    int size = textureSize(GodrayShadow, 0).x;
    pixel = clamp(pixel, ivec2(0), ivec2(size - 1));
    vec2 packedDepth = texelFetch(GodrayShadow, pixel + ivec2(0, size * slot), 0).rg;
    float shadow = dot(packedDepth, vec2(65280.0, 255.0)) / 65535.0;
    return 1.0 - smoothstep(shadow + bias, shadow + 2.0 * bias, depth);
}

vec3 volumetricGodray(bool cone, vec4 A, vec4 B, vec4 C, vec4 D, vec4 E, vec2 frag, float fragDist) {
    vec2 ndc = frag / ScreenSize * 2.0 - 1.0;
    vec3 viewRay = vec3((ndc + GodrayProjection.zw) / GodrayProjection.xy, -1.0);
    vec3 ray = mat3(GodrayInverseView) * viewRay;
    vec3 axis = D.xyz;
    vec3 right = E.xyz;
    vec3 up = cross(axis, right);
    vec3 origin = -vec3(dot(A.xyz, right), dot(A.xyz, up), dot(A.xyz, axis));
    vec3 dir = vec3(dot(ray, right), dot(ray, up), dot(ray, axis));
    // Clip the camera ray against the volume's enclosing box and the first visible scene surface.
    vec3 boxMin = vec3(-A.w, -A.w, 0.0);
    vec3 boxMax = vec3(A.w, A.w, D.w);
    vec3 inverseDir = mix(vec3(1.0), vec3(-1.0), lessThan(dir, vec3(0.0))) / max(abs(dir), vec3(0.000001));
    vec3 t0 = (boxMin - origin) * inverseDir;
    vec3 t1 = (boxMax - origin) * inverseDir;
    vec3 nearPlane = min(t0, t1);
    vec3 farPlane = max(t0, t1);
    float start = max(0.0, max(nearPlane.x, max(nearPlane.y, nearPlane.z)));
    float end = min(fragDist, min(farPlane.x, min(farPlane.y, farPlane.z)));
    if (end <= start)
        return vec3(0.0);
    float stepSize = (end - start) / 32.0;
    float jitter = hash12(frag);
    float sum = 0.0;
    float size = float(textureSize(GodrayShadow, 0).x);
    float feather = clamp(0.05 + B.y * 0.18, 0.05, 0.65);
    for (int i = 0; i < 32; i++) {
        vec3 p = origin + dir * (start + (float(i) + jitter) * stepSize);
        float z = p.z / D.w;
        float width = A.w * (cone ? max(z, 0.001) : 1.0);
        vec2 uv = p.xy / width;
        float edge = 1.0 - smoothstep(1.0 - feather, 1.0, length(uv));
        if (edge <= 0.0)
            continue;
        vec2 samplePos = (uv * 0.5 + 0.5) * size - 0.5;
        ivec2 base = ivec2(floor(samplePos));
        vec2 f = fract(samplePos);
        float bias = 0.03 / D.w;
        int slot = int(C.w);
        float a = godrayVisibility(base, slot, z, bias);
        float b = godrayVisibility(base + ivec2(1, 0), slot, z, bias);
        float c = godrayVisibility(base + ivec2(0, 1), slot, z, bias);
        float d = godrayVisibility(base + ivec2(1, 1), slot, z, bias);
        float lit = mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
        sum += lit * edge * smoothstep(0.0, 0.08, z) * (1.0 - smoothstep(0.63, 1.0, z));
    }
    float opticalDepth = sum * stepSize * length(ray) * B.x * 0.11;
    return C.rgb * (1.0 - exp(-opticalDepth)) * E.w * 0.65;
}

vec3 skyPanorama(int slot, vec2 uv, float blend) {
    if (slot == 0) return mix(texture(SkyStart0, uv).rgb, texture(SkyEnd0, uv).rgb, blend);
    if (slot == 1) return mix(texture(SkyStart1, uv).rgb, texture(SkyEnd1, uv).rgb, blend);
    if (slot == 2) return mix(texture(SkyStart2, uv).rgb, texture(SkyEnd2, uv).rgb, blend);
    return mix(texture(SkyStart3, uv).rgb, texture(SkyEnd3, uv).rgb, blend);
}

vec3 generatedSky(vec3 direction, vec2 uv, float time, float drift) {
    float angle = time * TAU;
    vec3 sun = vec3(-cos(angle), sin(angle), 0.0);
    float day = smoothstep(-0.18, 0.22, sun.y);
    float twilight = exp(-abs(sun.y) * 6.0);
    float horizon = exp(-abs(direction.y) * 4.0);
    float towardsSun = max(dot(direction, sun), 0.0);
    vec3 sky = mix(vec3(0.015, 0.024, 0.072), vec3(0.14, 0.39, 0.74), day);
    sky += horizon * mix(vec3(0.04, 0.06, 0.12), vec3(0.45, 0.44, 0.28), day);
    sky += vec3(0.72, 0.20, 0.07) * twilight * horizon * (0.15 + 0.85 * pow(towardsSun, 3.0));
    sky += vec3(1.0, 0.75, 0.41) * (smoothstep(0.9993, 0.9998, towardsSun) + 0.18 * pow(towardsSun, 42.0)) * day;
    sky += vec3(0.52, 0.64, 0.87) * smoothstep(0.9994, 0.99985, dot(direction, -sun)) * (1.0 - day);
    vec2 stars = uv * vec2(680.0, 340.0);
    float star = (1.0 - smoothstep(0.02, 0.25, length(fract(stars) - 0.5))) * step(0.982, hash12(floor(stars)));
    sky += star * (1.0 - day) * smoothstep(0.0, 0.2, direction.y);
    if (direction.y > 0.0) {
        vec2 p = direction.xz / (0.23 + direction.y) * 3.0 + vec2(drift, drift * 0.21);
        float cloud = smoothstep(0.51, 0.77, valueNoise(p) * 0.65 + valueNoise(p * 2.1) * 0.35);
        sky = mix(sky, mix(vec3(0.08, 0.1, 0.17), vec3(0.93, 0.92, 0.90), day),
                cloud * smoothstep(0.0, 0.12, direction.y) * 0.85);
    }
    return sky;
}

void applySkybox(bool dome, int slot, vec4 A, vec4 B, vec4 C, vec4 D, vec4 E, vec2 frag, float fragDist, inout Acc acc) {
    vec2 ndc = frag / ScreenSize * 2.0 - 1.0;
    // Reconstruct ray origin, ray direction, and scene depth through the full inverse view-projection matrix
    // so view bobbing, hurt-cam tilt, and TAA jitter baked into proj stay 100% locked to SceneDepth.
    vec4 wNear = InvViewProj * vec4(ndc, -1.0, 1.0);
    wNear.xyz /= wNear.w;
    vec4 wFar = InvViewProj * vec4(ndc, 1.0, 1.0);
    wFar.xyz /= wFar.w;
    vec3 rayOrigin = wNear.xyz;
    vec3 ray = normalize(wFar.xyz - wNear.xyz);
    vec3 up = cross(D.xyz, E.xyz);
    float feather = max(B.y, 0.001);
    bool painted = !dome && E.w > 5.5;
    float edgeDist;
    float hit;
    vec2 edgeUv;
    vec2 noiseUv;
    float edge;
    float border;
    if (dome) {
        float radius = A.w;
        vec3 oc = rayOrigin - A.xyz;
        edgeDist = length(oc) / radius;
        if (edgeDist >= 1.0) return;
        float along = -dot(ray, oc);
        hit = along + sqrt(max(0.0, along * along + radius * radius - dot(oc, oc)));
        edgeUv = ray.xz;
        noiseUv = edgeUv * 5.0;
        edge = 1.0 - smoothstep(1.0 - feather, 1.0, edgeDist);
        border = smoothstep(1.0 - feather * 1.8, 1.0, edgeDist);
    } else {
        float denom = dot(ray, D.xyz);
        if (abs(denom) < 0.0001) return;
        hit = dot(A.xyz - rayOrigin, D.xyz) / denom;
        vec3 local = rayOrigin + ray * hit - A.xyz;
        vec2 planePos = vec2(dot(local, E.xyz), dot(local, up));
        edgeUv = vec2(planePos.x / A.w, planePos.y / B.x);
        float shortHalf = max(min(A.w, B.x), 0.5);
        noiseUv = planePos / clamp(shortHalf, 1.0, 12.0) * 2.5;
        if (painted) {
            if (any(greaterThanEqual(abs(edgeUv), vec2(1.0)))) return;
            vec2 size = vec2(textureSize(SkyMasks, 0));
            vec2 uv = clamp((edgeUv * vec2(0.5, -0.5) + 0.5) * size.x, vec2(0.5), vec2(size.x - 0.5));
            uv.y += size.x * float(slot);
            float distance = (texture(SkyMasks, uv / size).r * 255.0 - 128.0) / 8.0;
            if (distance < 0.0) return;
            feather = max(0.5, feather * 9.0);
            edgeDist = 1.0 - distance;
            if (edgeDist >= 1.0) return;
            edge = 1.0 - smoothstep(1.0 - feather, 1.0, edgeDist);
            border = smoothstep(1.0 - feather * 1.8, 1.0, edgeDist);
        } else if (int(E.w + 0.5) == 1) {
            // Square opening: compute fade in world blocks relative to the shorter side so long tunnels
            // keep an even border on all four edges instead of fading out tens of blocks from the ends.
            float distFromEdge = min(A.w - abs(planePos.x), B.x - abs(planePos.y));
            if (distFromEdge <= 0.0) return;
            float featherBlocks = max(0.01, feather * shortHalf);
            edge = smoothstep(0.0, featherBlocks, distFromEdge);
            border = 1.0 - smoothstep(0.0, featherBlocks * 1.8, distFromEdge);
        } else {
            edgeDist = shapeDist(edgeUv, int(E.w + 0.5));
            if (edgeDist >= 1.0) return;
            edge = 1.0 - smoothstep(1.0 - feather, 1.0, edgeDist);
            border = smoothstep(1.0 - feather * 1.8, 1.0, edgeDist);
        }
    }
    float rawDepth = DepthOk < 0.5 ? 0.0 : texture(SceneDepth, frag / ScreenSize).r;
    float sceneDist;
    if (DepthOk < 0.5) {
        sceneDist = -1.0e6;
    } else if (rawDepth >= 0.99999) {
        sceneDist = 1.0e6;
    } else {
        vec4 wScene = InvViewProj * vec4(ndc, rawDepth * 2.0 - 1.0, 1.0);
        wScene.xyz /= wScene.w;
        sceneDist = length(wScene.xyz - rayOrigin);
    }
    float depthBias = min(0.45, 0.03 + hit * 0.0025);
    if (hit < 0.05 || hit > sceneDist + depthBias) return;
    vec4 settings = slot == 0 ? SkyData0 : slot == 1 ? SkyData1 : slot == 2 ? SkyData2 : SkyData3;
    vec3 direction = ray;
    direction.xz = rotate(direction.xz, settings.z);
    vec2 uv = vec2(fract(atan(direction.z, direction.x) / TAU + 0.5), acos(clamp(direction.y, -1.0, 1.0)) / (TAU * 0.5));
    vec3 sky = C.w < 0.0 ? generatedSky(direction, uv, B.z, settings.y) : skyPanorama(slot, uv, settings.w);
    vec2 noisePos = noiseUv + vec2(settings.y, settings.y * 0.27);
    float clouds = valueNoise(noisePos) * 0.65 + valueNoise(noisePos * 2.13) * 0.35;
    float cloud = smoothstep(0.38, 0.72, clouds) * border * settings.x;
    sky = mix(sky, vec3(0.72, 0.76, 0.82), cloud * 0.85);
    float alpha = edge * D.w * (1.0 - cloud * (1.0 - edge) * 0.65);
    acc.light = mix(acc.light, sky * C.rgb, alpha);
    acc.keep *= 1.0 - alpha;
    acc.touched = 1.0;
}

void applyFx(int slot, vec4 A, vec4 B, vec4 C, vec4 D, vec4 E, vec2 frag, float fragDist, inout Acc acc) {
    int effect = int(B.w + 0.5);
    int styleIndex = effect % 8;
    if (effect / 8 == 35) {
        applySkybox(styleIndex == 1, slot, A, B, C, D, E, frag, fragDist, acc);
        return;
    }
    if (effect / 8 == 18 && styleIndex >= 3) {
        vec3 light = volumetricGodray(styleIndex == 4, A, B, C, D, E, frag, fragDist);
        acc.light += light;
        if (any(greaterThan(light, vec3(0.0))))
            acc.touched = 1.0;
        return;
    }
    vec2 d = frag - A.xy;
    int shape = int(E.z + 0.5);
    float r = shapeDist(d, shape);
    float field = A.w;
    if (r >= field)
        return;
    // Geometry in front of the effect is untouched. The margin is the front of the effect's ball at this pixel,
    // capped at a block or so: a full field radius (as before 1.99) let a big effect paint itself onto a wall a few
    // blocks in front of it, i.e. show through the wall.
    float q = r / field;
    int code = int(B.w + 0.5);
    int kind = code / 8;
    int style = code - kind * 8;
    // The shield dome, iridescent bubble and 3D energy sphere are real spheres: their own front surface is the exact
    // test (nothing in front of the shell is touched), the cap below is for the volume-less effects.
    bool exactSphere = (kind == 15 || kind == 24 || kind == 30);
    float sphereMargin = D.w * sqrt(max(1.0 - q * q, 0.0));
    float margin = exactSphere ? sphereMargin : min(sphereMargin, clamp(D.w * 0.35, 0.5, 1.5));
    float front = B.z - margin;
    float band = exactSphere ? 0.08 : margin * 0.7 + 0.05; // the dome edge is a crisp depth test
    float w = D.z * smoothstep(front, front + band, fragDist);
    if (w <= 0.001)
        return;
    acc.touched = 1.0;
    acc.nearest = min(acc.nearest, front + margin * 0.35);

    vec2 dir = r > 0.001 ? d / r : vec2(0.0, 1.0);
    float edge = 1.0 - smoothstep(field * 0.55, field, r);
    float t = D.x;
    float pulse = 1.0 + D.y * 0.35 * sin(t * TAU);
    float strength = B.x * pulse;
    vec3 col = C.rgb;
    float halo = B.y;

    if (kind == 0) {
        // Gravity lens. A point mass seen through: a pixel at radius r shows what lies at r - E^2 / r, so the
        // background folds into a bright Einstein ring around the dark core. The bend fades out toward the field
        // edge so the effect has no visible rim.
        float core = A.z * (1.0 + D.y * 0.06 * sin(t * TAU));
        float einstein = style == 2 ? field * 0.3 : max(core * 1.45, 1.0);
        float bend = einstein * einstein / max(r, 0.5) * strength * edge;
        if (style == 1)
            bend = -bend * 0.45; // white hole: pushes outward, a magnifier with a bright heart
        float twist = E.x * 2.2 * edge * clamp(einstein / max(r, 0.5), 0.0, 3.0);
        vec2 target = A.xy + rotate(dir, twist) * (r - bend);
        acc.off += (target - frag) * w;
        acc.chroma = max(acc.chroma, 0.018 * strength * edge * w);
        if (style != 2) {
            float ang = atan(d.y, d.x);
            // Photon ring just outside the core, a softer glow beyond it, brighter on one side and slowly turning.
            float ringW = core * 0.09 + 0.8;
            float ring = exp(-pow((r - core * 1.16) / ringW, 2.0));
            float glow = exp(-max(r - core, 0.0) / (core * 0.6 + 1.0)) * 0.45;
            float side = 0.7 + 0.3 * cos(ang - C.w) + 0.12 * sin(ang * 3.0 + C.w * 1.7);
            float coreMask = 1.0 - smoothstep(core * 0.94, core * 1.03, r);
            if (style == 0) {
                acc.keep = min(acc.keep, 1.0 - coreMask * w);
                acc.light += col * (ring * 1.5 + glow) * halo * side * (1.0 - coreMask) * w;
            } else {
                vec3 hot = mix(col, vec3(1.0), 0.65);
                acc.light += hot * coreMask * 1.6 * w;
                acc.light += col * (ring * 1.2 + glow) * halo * side * w;
            }
        } else {
            // Glass: no core, just a faint rim so it reads as an object.
            float rim = exp(-pow((r - einstein) / (einstein * 0.08 + 0.8), 2.0));
            acc.light += col * rim * halo * 0.35 * w;
        }
    } else if (kind == 1) {
        // Shockwave: a ring runs from the centre to the field edge and fades; the pixels it crosses are pushed out
        // and pulled back (derivative of a gaussian), so the background visibly wobbles as it passes.
        int rings = style == 1 ? 3 : 1;
        for (int i = 0; i < 3; i++) {
            if (i >= rings)
                break;
            float p = fract(t * 0.5 + float(i) / float(rings));
            float radius = p * field;
            float width = field * 0.07 + 1.5;
            float x = (r - radius) / width;
            float env = exp(-x * x) * (1.0 - p) * smoothstep(0.0, 0.08, p);
            float push = -2.0 * x * env * strength * field * 0.035;
            acc.off += dir * push * w;
            acc.light += col * env * halo * 0.35 * w;
            acc.chroma = max(acc.chroma, 0.012 * env * strength * w);
        }
    } else if (kind >= 3) {
        applyNewFx(kind, style, A, B, C, D, E, frag, fragDist, d, r, dir, edge, t, strength, col, halo, w, acc);
    } else {
        // Heat haze: rising value noise moves the sample a few pixels, strongest in the middle of the ball.
        float fall = 1.0 - smoothstep(field * 0.3, field, r);
        float cell = max(field * (style == 1 ? 0.12 : 0.2), 3.0);
        vec2 q = (frag - A.xy) / cell;
        q.y -= t * 1.6;
        vec2 n = vec2(valueNoise(q), valueNoise(q + vec2(17.3, 5.1))) - 0.5;
        if (style == 1)
            n = vec2(n.x * 0.35, n.y * 1.6); // mirage: mostly vertical shimmer
        // 0.11: at 0.06 the shimmer only wobbled cell edges by ~3 px and read as nothing (seen in the dev check).
        acc.off += n * strength * field * 0.11 * fall * w;
        acc.light += col * halo * 0.08 * fall * w;
    }
}

void main() {
    vec2 frag = gl_FragCoord.xy;
    vec2 uv = frag / ScreenSize;
    vec4 base = texture(SceneColor, uv);
    if (LensCount <= 0) {
        fragColor = vec4(base.rgb, 1.0);
        return;
    }
    float fragDist = sceneDistance(frag);
    Acc acc = Acc(vec2(0.0), vec3(0.0), 1.0, 0.0, 1.0e9, 0.0, vec2(0.0), vec2(0.0), 0.0, 0.0, -1.0, 0.0, vec3(1.0),
            0.0, 0.0, 0.0, 0.0, vec3(1.0), 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0);
    applyFx(0, LensA0, LensB0, LensC0, LensD0, LensE0, frag, fragDist, acc);
    if (LensCount > 1)
        applyFx(1, LensA1, LensB1, LensC1, LensD1, LensE1, frag, fragDist, acc);
    if (LensCount > 2)
        applyFx(2, LensA2, LensB2, LensC2, LensD2, LensE2, frag, fragDist, acc);
    if (LensCount > 3)
        applyFx(3, LensA3, LensB3, LensC3, LensD3, LensE3, frag, fragDist, acc);
    if (acc.touched < 0.5) {
        fragColor = vec4(base.rgb, 1.0);
        return;
    }

    vec2 lo = CopyRect.xy + 0.5;
    vec2 hi = CopyRect.zw - 0.5;
    vec2 samplePx = frag + acc.off;
    // A bent sample that lands on something in front of the effect would drag that object into the lens: keep
    // this pixel's own colour instead.
    if (sceneDistance(clamp(samplePx, lo, hi)) < acc.nearest)
        acc.off = vec2(0.0);
    vec2 sp = frag + acc.off;
    vec2 sv = acc.off * acc.chroma * 4.0 + acc.split;
    // A split tap that lands on something in front would pull a coloured ghost of it in: drop the split there.
    if (dot(acc.split, acc.split) > 0.25
            && min(sceneDistance(clamp(sp + sv, lo, hi)), sceneDistance(clamp(sp - sv, lo, hi))) < acc.nearest)
        sv = acc.off * acc.chroma * 4.0;
    vec2 sR = clamp(sp + sv, lo, hi) / ScreenSize;
    vec2 sG = clamp(sp, lo, hi) / ScreenSize;
    vec2 sB = clamp(sp - sv, lo, hi) / ScreenSize;
    if (acc.bleed > 0.01) {
        // VHS colour bleed: red and blue are read from the left, so they smear to the right of bright things, and
        // the farther the brighter the picture is where it is read from.
        float lum = dot(texture(SceneColor, clamp(sp - vec2(acc.bleed * 0.7, 0.0), lo, hi) / ScreenSize).rgb,
                vec3(0.2126, 0.7152, 0.0722));
        float bd = acc.bleed * (0.3 + 1.7 * lum);
        vec2 pr = clamp(sp - vec2(bd * 0.6, 0.0), lo, hi);
        vec2 pb = clamp(sp - vec2(bd * 1.6, 0.0), lo, hi);
        if (min(sceneDistance(pr), sceneDistance(pb)) >= acc.nearest) {
            sR = pr / ScreenSize;
            sB = pb / ScreenSize;
        }
    }
    // Anaglyph: the red-cyan pair, so green comes from the blue (right-eye) tap.
    vec3 c = vec3(texture(SceneColor, sR).r, texture(SceneColor, mix(sG, sB, step(0.5, acc.ana))).g, texture(SceneColor, sB).b);

    // Zoom streak: up to 16 taps along the streak (at most 6 px apart), jittered per pixel against banding; taps on
    // geometry in front of the effect are skipped.
    if (dot(acc.streak, acc.streak) > 0.25) {
        int n = int(clamp(acc.steps, 4.0, 16.0));
        vec2 st = acc.streak;
        float len = length(st);
        float cap = float(n) * 6.0;
        if (len > cap)
            st *= cap / len;
        float jit = hash12(frag) - 0.5;
        vec3 sum = c;
        float cnt = 1.0;
        for (int i = 1; i < 16; i++) {
            if (i >= n)
                break;
            vec2 p = clamp(sp + st * ((float(i) + jit) / float(n - 1)), lo, hi);
            if (sceneDistance(p) < acc.nearest)
                continue;
            sum += texture(SceneColor, p / ScreenSize).rgb;
            cnt += 1.0;
        }
        c = sum / cnt;
    }
    // Frost disc: 8 taps on a golden-angle spiral, rotated per pixel; same depth rule.
    if (acc.blur > 0.5) {
        float rot0 = hash12(frag + 7.0) * TAU;
        vec3 sum = c;
        float cnt = 1.0;
        for (int i = 0; i < 8; i++) {
            float rr = acc.blur * sqrt((float(i) + 0.5) / 8.0);
            float a = rot0 + float(i) * 2.39996;
            vec2 p = clamp(sp + vec2(cos(a), sin(a)) * rr, lo, hi);
            if (sceneDistance(p) < acc.nearest)
                continue;
            sum += texture(SceneColor, p / ScreenSize).rgb;
            cnt += 1.0;
        }
        c = sum / cnt;
    }

    // Bloom: the bright parts of 8 taps around the pixel (depth-checked) are added back, so bright pixels glow.
    if (acc.bloom > 0.01) {
        float rot1 = hash12(frag + 3.0) * TAU;
        vec3 glow = vec3(0.0);
        for (int i = 0; i < 8; i++) {
            float rr = acc.bloomR * sqrt((float(i) + 0.5) / 8.0);
            float a = rot1 + float(i) * 2.39996;
            vec2 p = clamp(sp + vec2(cos(a), sin(a)) * rr, lo, hi);
            if (sceneDistance(p) < acc.nearest)
                continue;
            glow += max(texture(SceneColor, p / ScreenSize).rgb - 0.55, 0.0);
        }
        c += glow / 8.0 * acc.bloom * 1.6;
    }
    c *= acc.gain;
    c = mix(c, c * acc.mulCol, acc.mulAmt);

    c = c * acc.keep + acc.light;

    if (acc.tintMode > -0.5 && acc.tintAmt > 0.001) {
        float l = dot(c, vec3(0.2126, 0.7152, 0.0722));
        vec3 tc;
        int mode = int(acc.tintMode + 0.5);
        if (mode == 0) {
            tc = vec3(l) * acc.tintCol;
        } else if (mode == 1) {
            tc = vec3(1.0) - clamp(c, 0.0, 1.0);
        } else if (mode == 2) {
            tc = heatPalette(l);
        } else {
            tc = vec3(dot(c, vec3(0.393, 0.769, 0.189)), dot(c, vec3(0.349, 0.686, 0.168)),
                      dot(c, vec3(0.272, 0.534, 0.131)));
        }
        c = mix(c, tc, acc.tintAmt);
    }
    if (acc.levels > 0.5 && acc.levelsAmt > 0.001) {
        float lv = max(acc.levels - 1.0, 1.0);
        c = mix(c, floor(clamp(c, 0.0, 1.0) * lv + 0.5) / lv, acc.levelsAmt);
    }
    if (acc.desat > 0.001)
        c = mix(c, vec3(dot(c, vec3(0.2126, 0.7152, 0.0722))), acc.desat);
    if (acc.grain > 0.001)
        c += (hash12(frag + vec2(acc.grainT * 17.0, acc.grainT * 3.7)) - 0.5) * acc.grain;
    c *= 1.0 - clamp(acc.vig, 0.0, 1.0);
    if (acc.scan > 0.5)
        c *= 1.0 - acc.scanAmt * (0.5 + 0.5 * cos(frag.y * TAU / acc.scan));
    fragColor = vec4(c, 1.0);
}
