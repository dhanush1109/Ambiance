package com.ambiance.hycross.ui.light

/** The shaders (AGSL, Android 13 and newer). [CabinPainter] does the same sums for the small pictures and for older phones. */
internal object Shaders {

    /**
     * How the car's own effects move, as near as their names tell: the controller says nothing about them.
     * s: from nose to tail, a: once round the cabin, t: rounds so far. Colour in rgb, strength in a.
     */
    private const val MOVING = """
        uniform shader uPal;     // the effect's colours, 256 wide, going round
        uniform float uCount;    // how many
        uniform float uKind;     // 1 flow, 2 wave, 3 trail, 4 breathe, 5 jump, 6 flash

        float3 pal(float x) { float3 c = uPal.eval(float2(fract(x) * 256.0, 0.5)).rgb; return c * c * (0.3 + 0.7 * c); }
        float3 one(float k) { return pal((mod(k, uCount) + 0.5) / uCount); }

        float4 moving(float s, float a, float t) {
            if (uKind < 1.5) return float4(pal(s * 0.62 - t), 1.0);
            if (uKind < 2.5) {
                float w = 0.5 + 0.5 * cos(6.2831853 * (s * 1.3 - t * 2.0));
                return float4(pal(s * 0.35 - t * 0.5), 0.2 + 0.8 * w * w);
            }
            if (uKind < 3.5) {
                float d = fract(t * 2.0 - a);
                return float4(pal(t * 0.5 - d * 0.25), 0.07 + 0.93 * exp(-d * 4.6));
            }
            if (uKind < 4.5) {
                float w = 0.5 - 0.5 * cos(6.2831853 * fract(t * 2.0));
                return float4(one(floor(t * 2.0)), 0.1 + 0.9 * w);
            }
            float f = fract(t * 3.0);
            if (uKind < 5.5) return float4(one(floor(t * 3.0)), 0.78 + 0.22 * exp(-f * 7.0));
            return float4(one(floor(t * 3.0)), 0.14 + 0.86 * exp(-f * 4.2));
        }
    """

    /** Bright turns towards white, dark keeps its steps: linear light as a photograph shows it. */
    private const val DEVELOP = """
        float hash(float2 p) { float3 q = fract(float3(p.xyx) * 0.1031); q += dot(q, q.yzx + 33.33); return fract((q.x + q.y) * q.z); }
        half4 develop(float3 x, float2 p) {
            float m = max(x.r, max(x.g, x.b));
            x = mix(x, float3(m), 0.55 * smoothstep(1.2, 6.0, m));
            float3 o = pow(1.0 - exp(-1.15 * x), float3(0.4545));
            // finer than the screen's steps of dark, or they would show as rings
            o += (hash(p) + hash(p + 17.0) - 1.0) / 255.0;
            return half4(half3(clamp(o, 0.0, 1.0)), 1.0);
        }
    """

    /** The whole screen: the car in its light, and that light in the room around it. */
    const val STAGE = """
        uniform shader uA;       // light of the front cabin, of the handles and feet, and the moon; as square roots
        uniform shader uB;       // where the car is, and the lamps themselves
        uniform float2 uImg;     // size of both, px
        uniform float3 uScaleA;
        uniform float2 uScaleB;
        uniform float2 uCar;     // the picture's middle on the screen, px
        uniform float2 uTurn;    // cosine and sine of how far it is turned
        uniform float uPx;       // screen px to one of the picture's
        uniform float uShow;     // how much of the picture is there
        uniform float uMoon;
        uniform float uRoom;     // how much light the room catches
        uniform float3 uFront[4];
        uniform float3 uFeet[4];
        uniform float4 uWave[4]; // x, y, how far, how soft; the oldest lies under the others
        uniform float2 uHow[4];  // moving light or not; how much its edge glows
        uniform float2 uLit;     // front, feet
        uniform float2 uPulse;
        uniform float uTime;
        uniform float4 uLine[9]; // lamps that light the room, picture px from its middle: six of the front, three of the feet
        $MOVING
        $DEVELOP

        float near(float2 q, float4 l, float r) {
            float2 v = l.zw - l.xy;
            float2 d = q - l.xy - v * clamp(dot(q - l.xy, v) / max(dot(v, v), 1.0), 0.0, 1.0);
            float k = 1.0 + dot(d, d) / (r * r);
            return 1.0 / (k * sqrt(k));
        }

        half4 main(float2 p) {
            float2 v = (p - uCar) / uPx;
            float2 q = float2(v.x * uTurn.x + v.y * uTurn.y, v.y * uTurn.x - v.x * uTurn.y);
            float2 at = q + 0.5 * uImg;

            float3 f = uFront[0];
            float3 g = uFeet[0];
            float4 mv = float4(0.0);
            if (uKind > 0.5) {
                mv = moving(at.y / uImg.y, atan(q.x, -q.y * 0.45) / 6.2831853 + 0.5, uTime);
                mv.rgb *= mv.a;
            }
            f = mix(f, mv.rgb, uHow[0].x);
            g = mix(g, mv.rgb, uHow[0].x);
            float edge = 0.0;
            for (int i = 1; i < 4; i++) {
                float d = distance(p, uWave[i].xy);
                float k = 1.0 - smoothstep(uWave[i].z - uWave[i].w, uWave[i].z + uWave[i].w * 0.35, d);
                f = mix(f, mix(uFront[i], mv.rgb, uHow[i].x), k);
                g = mix(g, mix(uFeet[i], mv.rgb, uHow[i].x), k);
                float e = (d - uWave[i].z + 0.3 * uWave[i].w) / (0.55 * uWave[i].w + 1.0);
                edge += uHow[i].y * exp(-e * e);
            }
            float2 lit = uLit * (1.0 + uPulse);
            f *= lit.x;
            g *= lit.y;

            float3 x = float3(0.0);
            float covered = 0.0;
            if (at.x > 0.0 && at.y > 0.0 && at.x < uImg.x && at.y < uImg.y && uShow > 0.0) {
                float3 a = uA.eval(at).rgb;
                float3 b = uB.eval(at).rgb;
                if (uPx < 0.7) { // smaller than drawn: a finer look, or thin lamps would break up as it moves
                    float o = 0.35 / uPx;
                    a = 0.2 * (a + uA.eval(at + float2(o, o * 0.4)).rgb + uA.eval(at + float2(-o * 0.4, o)).rgb
                        + uA.eval(at + float2(-o, -o * 0.4)).rgb + uA.eval(at + float2(o * 0.4, -o)).rgb);
                    b = 0.3333 * (b + uB.eval(at + float2(o, o * 0.4)).rgb + uB.eval(at + float2(-o, -o * 0.4)).rgb);
                }
                a = a * a * uScaleA;
                float2 core = b.gb * b.gb * uScaleB;
                x = a.r * f + a.g * g + a.b * float3(0.55, 0.63, 0.78) * uMoon + 0.6 * (core.x * f + core.y * g);
                x *= uShow;
                covered = b.r * uShow;
            }
            float roomF = 0.0;
            float roomG = 0.0;
            for (int i = 0; i < 6; i++) roomF += near(q, uLine[i], 0.23 * uImg.x);
            for (int i = 6; i < 9; i++) roomG += near(q, uLine[i], 0.2 * uImg.x);
            x += (roomF * f + 1.3 * roomG * g) * uRoom * (1.0 - 0.86 * covered);
            x *= 1.0 + 0.9 * edge;
            return develop(x, p);
        }
    """

    /** A small picture of the cabin in one light, moving or not: for the looks and the effects to choose from. */
    const val LOOK = """
        uniform shader uA;
        uniform shader uB;
        uniform float2 uImg;
        uniform float3 uScaleA;
        uniform float2 uScaleB;
        uniform float2 uSize;
        uniform float2 uMid;     // the picture's px in the middle of the view
        uniform float uPer;      // the picture's px to one of the view's
        uniform float uLying;    // 1: on its side, nose to the right
        uniform float3 uFront;
        uniform float3 uFeet;
        uniform float uMoves;
        uniform float uTime;
        uniform float uGlow;
        $MOVING
        $DEVELOP

        half4 main(float2 p) {
            float2 v = (p - 0.5 * uSize) * uPer;
            float2 q = mix(v, float2(v.y, -v.x), uLying);
            float2 at = q + uMid;
            if (at.x < 0.0 || at.y < 0.0 || at.x > uImg.x || at.y > uImg.y) return half4(0.0, 0.0, 0.0, 1.0);
            float3 a = uA.eval(at).rgb;
            float3 b = uB.eval(at).rgb;
            if (uPer > 1.35) {
                float o = 0.34 * uPer;
                a = 0.2 * (a + uA.eval(at + float2(o, o * 0.4)).rgb + uA.eval(at + float2(-o * 0.4, o)).rgb
                    + uA.eval(at + float2(-o, -o * 0.4)).rgb + uA.eval(at + float2(o * 0.4, -o)).rgb);
                b = 0.3333 * (b + uB.eval(at + float2(o, o * 0.4)).rgb + uB.eval(at + float2(-o, -o * 0.4)).rgb);
            }
            float3 f = uFront;
            float3 g = uFeet;
            if (uMoves > 0.5) {
                float2 c = at - 0.5 * uImg;
                float4 m = moving(at.y / uImg.y, atan(c.x, -c.y * 0.45) / 6.2831853 + 0.5, uTime);
                f = m.rgb * m.a * 0.85;
                g = f * 0.8;
            }
            a = a * a * uScaleA;
            float2 core = b.gb * b.gb * uScaleB;
            float3 x = (a.r + 0.6 * core.x) * f + (a.g + 0.6 * core.y) * g;
            x = x * uGlow + a.b * float3(0.55, 0.63, 0.78) * 0.8;
            return develop(x, p);
        }
    """

    /** Glass over whatever is behind it: bent at the rim, brighter where it catches light. Given the blurred screen. */
    const val GLASS = """
        uniform shader content;
        uniform float2 uAt;      // the pane, px
        uniform float2 uSize;
        uniform float uRound;    // corner radius
        uniform float uRim;      // how wide the bent edge is
        uniform float uBend;
        uniform float uTint;     // darkens, for words to stand on
        uniform float uLift;     // pressed or chosen: lighter

        float box(float2 p, float2 b, float r) { float2 q = abs(p) - b + r; return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r; }

        half4 main(float2 p) {
            float2 h = uSize * 0.5;
            float2 q = p - uAt - h;
            float d = box(q, h, uRound);
            float2 e = float2(1.0, 0.0);
            float2 n = normalize(float2(box(q + e.xy, h, uRound) - box(q - e.xy, h, uRound), box(q + e.yx, h, uRound) - box(q - e.yx, h, uRound)) + 0.0001);
            float t = clamp(1.0 + d / uRim, 0.0, 1.0);        // 0 inside, 1 at the edge
            float bend = t * t * t * uBend;
            float3 c = content.eval(p - n * bend).rgb;
            float m = max(c.r, max(c.g, c.b));
            c = mix(float3(dot(c, float3(0.3, 0.5, 0.2))), c, 1.25);                   // glass keeps colours rich
            c = c * (1.0 - uTint) + float3(0.035 + 0.05 * uLift);
            float up = dot(n, normalize(float2(-0.45, -0.9)));
            float rim = smoothstep(uRim * 0.16 + 1.5, 0.0, -d);
            c += rim * (0.10 + 0.55 * m) * (0.30 + 0.70 * up * up);
            float a = clamp(0.5 - d, 0.0, 1.0);
            return half4(half3(clamp(c, 0.0, 1.0)) * half(a), half(a));
        }
    """
}
