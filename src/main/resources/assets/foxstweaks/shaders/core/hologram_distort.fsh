#version 150

// Fox's Tweaks hologram screen effects (gravity lens, shockwave ripple, heat haze). Original code.
//
// Every effect only moves where the frame is sampled (plus a little added light), all in pixels:
//   LensA = centre x, centre y, core radius, field radius   (pixels)
//   LensB = strength, halo, centre distance (blocks), kind * 4 + style   (kind 0 lens, 1 ripple, 2 haze)
//   LensC = colour rgb, phase (radians: rotation speed x time + the layer's spin)
//   LensD = time (seconds x speed), pulse, fade, field radius (blocks)
//   LensE = twist (-1..1)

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
};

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
    int kind = code / 4;
    int style = code - kind * 4;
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
    Acc acc = Acc(vec2(0.0), vec3(0.0), 1.0, 0.0, 1.0e9, 0.0);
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
    vec2 sR = clamp(frag + acc.off * (1.0 + acc.chroma * 4.0), lo, hi) / ScreenSize;
    vec2 sG = clamp(frag + acc.off, lo, hi) / ScreenSize;
    vec2 sB = clamp(frag + acc.off * (1.0 - acc.chroma * 4.0), lo, hi) / ScreenSize;
    vec3 c = vec3(texture(SceneColor, sR).r, texture(SceneColor, sG).g, texture(SceneColor, sB).b);
    c = c * acc.keep + acc.light;
    fragColor = vec4(c, 1.0);
}
