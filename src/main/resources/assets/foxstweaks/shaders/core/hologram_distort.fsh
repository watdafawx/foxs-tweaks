#version 150

// Fox's Tweaks hologram screen effects. Original code.
//
// Each effect moves where the frame is sampled, and may add light, split colours, average a few depth-checked taps
// (zoom streak, frost disc; at most 16) or recolour the result (tint, posterize, scanlines). All sizes in pixels:
//   LensA = centre x, centre y, core radius, field radius   (pixels)
//   LensB = strength, halo, centre distance (blocks), kind * 8 + style
//           kind: 0 lens, 1 ripple, 2 haze, 3 vortex, 4 chroma, 5 glitch, 6 zoom, 7 frost, 8 tint, 9 kaleido, 10 pixelate,
//                 11 shimmer, 12 caustics, 13 scanner, 14 rain, 15 shield, 16 lightning, 17 vhs
//   LensC = colour rgb, phase (radians: rotation speed x time + the layer's spin)
//   LensD = time (seconds x speed), pulse, fade, field radius (blocks)
//   LensE = twist (-1..1), count (the kind's option: arms, rays, slices, steps, grain, levels, wedges, cells)

uniform sampler2D SceneColor;
uniform sampler2D SceneDepth;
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
    } else {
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
    }
}

void applyFx(vec4 A, vec4 B, vec4 C, vec4 D, vec4 E, vec2 frag, float fragDist, inout Acc acc) {
    vec2 d = frag - A.xy;
    float r = length(d);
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
    // The shield dome is a real sphere: its own front surface is the exact test (nothing in front of the shell is
    // touched), the cap below is for the volume-less effects.
    float sphereMargin = D.w * sqrt(max(1.0 - q * q, 0.0));
    float margin = kind == 15 ? sphereMargin : min(sphereMargin, clamp(D.w * 0.35, 0.5, 1.5));
    float front = B.z - margin;
    float band = kind == 15 ? 0.08 : margin * 0.7 + 0.05; // the dome edge is a crisp depth test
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
    applyFx(LensA0, LensB0, LensC0, LensD0, LensE0, frag, fragDist, acc);
    if (LensCount > 1)
        applyFx(LensA1, LensB1, LensC1, LensD1, LensE1, frag, fragDist, acc);
    if (LensCount > 2)
        applyFx(LensA2, LensB2, LensC2, LensD2, LensE2, frag, fragDist, acc);
    if (LensCount > 3)
        applyFx(LensA3, LensB3, LensC3, LensD3, LensE3, frag, fragDist, acc);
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
