#version 150

// Fox's Tweaks hologram screen effects. Original code.
//
// Each effect moves where the frame is sampled, and may add light, split colours, average a few depth-checked taps
// (zoom streak, frost disc; at most 16) or recolour the result (tint, posterize, scanlines). All sizes in pixels:
//   LensA = centre x, centre y, core radius, field radius   (pixels)
//   LensB = strength, halo, centre distance (blocks), kind * 8 + style
//           kind: 0 lens, 1 ripple, 2 haze, 3 vortex, 4 chroma, 5 glitch, 6 zoom, 7 frost, 8 tint, 9 kaleido, 10 pixelate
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
};

// Kinds 3..10. Everything is scaled by w (fade x depth band) so geometry in front of the effect stays untouched.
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
    } else {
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
    float margin = min(D.w * sqrt(max(1.0 - q * q, 0.0)), clamp(D.w * 0.35, 0.5, 1.5));
    float front = B.z - margin;
    float w = D.z * smoothstep(front, front + margin * 0.7 + 0.05, fragDist);
    if (w <= 0.001)
        return;
    acc.touched = 1.0;
    acc.nearest = min(acc.nearest, front + margin * 0.35);

    int code = int(B.w + 0.5);
    int kind = code / 8;
    int style = code - kind * 8;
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
            0.0, 0.0, 0.0, 0.0);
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
    vec3 c = vec3(texture(SceneColor, sR).r, texture(SceneColor, sG).g, texture(SceneColor, sB).b);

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
            // Heat camera: black, blue, magenta, red, yellow, white.
            float h = clamp(l, 0.0, 1.0) * 5.0;
            vec3 k0 = vec3(0.0, 0.0, 0.05), k1 = vec3(0.1, 0.0, 0.6), k2 = vec3(0.75, 0.0, 0.6),
                 k3 = vec3(1.0, 0.15, 0.0), k4 = vec3(1.0, 0.85, 0.0), k5 = vec3(1.0);
            tc = h < 1.0 ? mix(k0, k1, h) : h < 2.0 ? mix(k1, k2, h - 1.0) : h < 3.0 ? mix(k2, k3, h - 2.0)
                    : h < 4.0 ? mix(k3, k4, h - 3.0) : mix(k4, k5, h - 4.0);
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
    if (acc.scan > 0.5)
        c *= 1.0 - acc.scanAmt * (0.5 + 0.5 * cos(frag.y * TAU / acc.scan));
    fragColor = vec4(c, 1.0);
}
