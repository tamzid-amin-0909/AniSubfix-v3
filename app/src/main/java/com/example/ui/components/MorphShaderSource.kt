package com.example.ui.components

import android.os.Build
import androidx.annotation.RequiresApi

/**
 * GPU-accelerated AGSL shader for all 20 distinct Framer-inspired morphing transitions
 * (1 = Love Heart, 2 = Liquid Wave, 3 = Lava Flow, ... 20 = Portal Zoom) on Android 13+.
 *
 * Uses `float uMode` for broad GPU driver compatibility across Android 13–17.
 * Handles `uIntensity = 0.0` gracefully: base geometric morph stays active and smooth
 * with zero distortion wobble, while raising intensity amplifies displacement and glow.
 * Edge glow / white shade is strictly gated by `uGlowEnabled` (default 0.0 = off).
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal object MorphShaderSource {

    const val IMAGE_MORPH_SHADER = """
        uniform shader uPrev;
        uniform shader uNext;
        uniform float2 uSize;
        uniform float2 uPrevSize;
        uniform float2 uNextSize;
        uniform float uProgress;
        uniform float uIntensity;
        uniform float uMode;
        uniform float uGlowEnabled;

        float2 coverSample(float2 uv, float2 targetSize, float2 srcSize) {
            float targetAspect = max(targetSize.x, 1.0) / max(targetSize.y, 1.0);
            float srcAspect = max(srcSize.x, 1.0) / max(srcSize.y, 1.0);
            float2 s = uv;
            if (srcAspect > targetAspect) {
                float r = targetAspect / srcAspect;
                s.x = (uv.x - 0.5) * r + 0.5;
            } else {
                float r = srcAspect / targetAspect;
                s.y = (uv.y - 0.5) * r + 0.5;
            }
            return clamp(s, 0.0, 1.0) * srcSize;
        }

        float hash21(float2 p) {
            p = fract(p * float2(123.34, 456.21));
            p += dot(p, p + 45.32);
            return fract(p.x * p.y);
        }

        float valueNoise(float2 p) {
            float2 i = floor(p);
            float2 f = fract(p);
            float2 u = f * f * (3.0 - 2.0 * f);
            float a = hash21(i);
            float b = hash21(i + float2(1.0, 0.0));
            float c = hash21(i + float2(0.0, 1.0));
            float d = hash21(i + float2(1.0, 1.0));
            return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
        }

        float heartSdf(float2 p) {
            p.x = abs(p.x);
            if (p.y + p.x > 1.0) {
                float2 q = p - float2(0.25, 0.75);
                return sqrt(dot(q, q)) - 0.35355339;
            }
            float2 q1 = p - float2(0.0, 1.0);
            float s = 0.5 * max(p.x + p.y, 0.0);
            float2 q2 = p - float2(s, s);
            return sqrt(min(dot(q1, q1), dot(q2, q2))) * sign(p.x - p.y);
        }

        half4 main(float2 fragCoord) {
            float2 safeSize = max(uSize, float2(1.0, 1.0));
            float2 uv = fragCoord / safeSize;
            float aspect = safeSize.x / safeSize.y;
            float p = clamp(uProgress, 0.0, 1.0);
            float env = sin(p * 3.14159265);
            float inten = max(uIntensity, 0.0);
            float m = uMode;

            float2 centered = float2((uv.x - 0.5) * aspect, uv.y - 0.5);
            float mask = p;
            float2 uvPrev = uv;
            float2 uvNext = uv;
            half3 glowColor = half3(0.10, 0.11, 0.14);
            float glowAmount = 0.0;

            if (m < 1.5) {
                // 1. LOVE HEART: smooth expanding heart mask (matches Framer LiquidImageMorph)
                float pulse = 1.0 + sin(p * 12.56637) * 0.05 * env * inten;
                float heartScale = max(0.03, (p * 0.7 + p * p * p * 3.8) * pulse);
                float2 hp = float2(centered.x, -centered.y + 0.18 * (1.0 - p)) / heartScale;
                hp.y += 0.5;
                float d = heartSdf(hp);
                mask = 1.0 - smoothstep(-0.08, 0.08, d);
                float2 dir = centered / max(length(centered), 0.001);
                float disp = exp(-abs(d) * 5.0) * 0.045 * env * inten;
                uvPrev = clamp(uv + dir * disp, 0.0, 1.0);
                uvNext = clamp(uv - dir * disp * 0.6, 0.0, 1.0);
                glowColor = half3(0.95, 0.25, 0.48);
                glowAmount = 3.8 * mask * (1.0 - mask) * env * 0.65;
            } else if (m < 2.5) {
                // 2. LIQUID WAVE: sweeping diagonal fluid wave
                float w1 = sin(uv.y * 8.0 + p * 6.0) * 0.10 + sin(uv.x * 6.0 - p * 4.5) * 0.06;
                float edge = (uv.x * 0.78 + uv.y * 0.22) + w1 * (0.25 + 0.75 * env) * min(inten, 1.6);
                float th = p * 1.48 - 0.24;
                mask = 1.0 - smoothstep(th - 0.12, th + 0.12, edge);
                float2 disp = float2(sin(uv.y * 12.0 + p * 6.283) * 0.04, cos(uv.x * 9.0 + p * 5.0) * 0.025) * env * inten;
                uvPrev = clamp(uv + disp, 0.0, 1.0);
                uvNext = clamp(uv - disp * 0.75, 0.0, 1.0);
                glowColor = half3(0.92, 0.94, 0.98);
                glowAmount = 3.4 * mask * (1.0 - mask) * env;
            } else if (m < 3.5) {
                // 3. LAVA FLOW: rising molten blobs
                float n = valueNoise(uv * 3.8 + float2(0.0, -p * 2.2)) * 0.34 + valueNoise(uv * 7.2 + float2(p * 1.1, -p * 3.2)) * 0.14;
                float field = (1.0 - uv.y) + (n - 0.24) * inten;
                float th = p * 1.56 - 0.28;
                mask = 1.0 - smoothstep(th - 0.09, th + 0.09, field);
                float2 disp = float2((n - 0.24) * 0.14 * env, -0.06 * env) * inten;
                uvPrev = clamp(uv + disp, 0.0, 1.0);
                uvNext = clamp(uv - disp * 0.65, 0.0, 1.0);
                glowColor = half3(1.0, 0.42, 0.10);
                glowAmount = 4.2 * mask * (1.0 - mask) * env * 0.72;
            } else if (m < 4.5) {
                // 4. WATER RIPPLE: concentric pond ripples expanding from center
                float d = length(centered);
                float maxR = length(float2(aspect * 0.5, 0.5)) * 1.15;
                float wave = sin(d * 28.0 - p * 18.0) * exp(-d * 1.6) * env * inten;
                float2 dir = centered / max(d, 0.001);
                uvPrev = clamp(uv + dir * wave * 0.045, 0.0, 1.0);
                uvNext = clamp(uv - dir * wave * 0.032, 0.0, 1.0);
                float th = p * maxR;
                mask = 1.0 - smoothstep(th - 0.10, th + 0.10, d + wave * 0.02);
                glowColor = half3(0.45, 0.80, 1.0);
                glowAmount = 3.6 * mask * (1.0 - mask) * env * 0.6;
            } else if (m < 5.5) {
                // 5. VORTEX SWIRL: twisting whirlpool reveal
                float d = length(centered);
                float maxR = length(float2(aspect * 0.5, 0.5)) * 1.15;
                float angle = max(0.0, 1.0 - d * 1.15) * 2.4 * env * inten;
                float s = sin(angle);
                float c = cos(angle);
                float2 rot = float2(centered.x * c - centered.y * s, centered.x * s + centered.y * c);
                uvPrev = clamp(float2(rot.x / aspect + 0.5, rot.y + 0.5), 0.0, 1.0);
                float2 rotN = float2(centered.x * c + centered.y * s, -centered.x * s + centered.y * c);
                uvNext = clamp(float2(rotN.x / aspect + 0.5, rotN.y + 0.5), 0.0, 1.0);
                float th = p * maxR;
                mask = 1.0 - smoothstep(th - 0.14, th + 0.14, d);
                glowColor = half3(0.65, 0.45, 1.0);
                glowAmount = 3.0 * mask * (1.0 - mask) * env * 0.5;
            } else if (m < 6.5) {
                // 6. LIQUID GLASS: refracted diagonal glass sweep
                float edge = (uv.x * 0.65 - uv.y * 0.35 + 0.35);
                float th = p * 1.38 - 0.19;
                mask = 1.0 - smoothstep(th - 0.10, th + 0.10, edge);
                float band = 4.0 * mask * (1.0 - mask);
                float2 refract = float2(0.035, -0.025) * band * env * inten;
                uvPrev = clamp(uv + refract, 0.0, 1.0);
                uvNext = clamp(uv - refract * 0.7, 0.0, 1.0);
                glowColor = half3(0.85, 0.95, 1.0);
                glowAmount = 4.2 * mask * (1.0 - mask) * env * 0.65;
            } else if (m < 7.5) {
                // 7. INK BLEED: organic watercolor bloom
                float n = valueNoise(uv * 5.0) * 0.55 + valueNoise(uv * 11.0 + 3.1) * 0.30;
                float d = length(centered) * 0.9 + (n - 0.45) * (0.2 + 0.45 * inten);
                float maxR = length(float2(aspect * 0.5, 0.5)) * 1.2;
                float th = p * maxR;
                mask = 1.0 - smoothstep(th - 0.12, th + 0.12, d);
                glowColor = half3(0.04, 0.04, 0.08);
                glowAmount = 0.0;
            } else if (m < 8.5) {
                // 8. PIXEL MELT: diagonal dissolving mosaic blocks
                float2 cell = floor(uv * float2(10.0, 8.0));
                float delay = ((cell.x + cell.y) / 18.0) * 0.55 + hash21(cell) * 0.15 * min(inten, 1.0);
                float localP = clamp((p - delay) / 0.35, 0.0, 1.0);
                mask = smoothstep(0.0, 1.0, localP);
                float2 jitter = (float2(hash21(cell + 1.0), hash21(cell + 7.0)) - 0.5) * 0.03 * env * inten;
                uvPrev = clamp(uv + jitter, 0.0, 1.0);
                uvNext = clamp(uv - jitter, 0.0, 1.0);
                glowColor = half3(0.30, 0.90, 0.85);
                glowAmount = 2.5 * mask * (1.0 - mask) * env * 0.4;
            } else if (m < 9.5) {
                // 9. WAVE CURTAIN: parting center ribbons
                float wave = sin(uv.y * 10.0 + p * 4.0) * 0.04 * env * inten;
                float distX = abs(uv.x - 0.5) + wave;
                float th = p * 0.58;
                mask = 1.0 - smoothstep(th - 0.07, th + 0.07, distX);
                glowColor = half3(0.95, 0.85, 0.65);
                glowAmount = 3.2 * mask * (1.0 - mask) * env * 0.5;
            } else if (m < 10.5) {
                // 10. RADIAL BLOOM: 7-petal lotus burst
                float a = atan(centered.y, centered.x);
                float d = length(centered);
                float maxR = length(float2(aspect * 0.5, 0.5)) * 1.25;
                float petals = 1.0 + cos(a * 7.0 + p * (1.2 + 2.0 * inten)) * (0.14 + 0.12 * min(inten, 1.2));
                float th = p * maxR * 1.35;
                mask = 1.0 - smoothstep(th - 0.12, th + 0.12, d / max(petals, 0.4));
                glowColor = half3(1.0, 0.62, 0.78);
                glowAmount = 3.6 * mask * (1.0 - mask) * env * 0.6;
            } else if (m < 11.5) {
                // 11. HEAT HAZE: rising thermal shimmer
                float shimmer = sin(uv.y * 22.0 - p * 12.0) * 0.03 * env * inten;
                uvPrev = clamp(uv + float2(shimmer, 0.0), 0.0, 1.0);
                uvNext = clamp(uv - float2(shimmer, 0.0), 0.0, 1.0);
                float field = (1.0 - uv.y) + shimmer * 1.5;
                float th = p * 1.28 - 0.14;
                mask = 1.0 - smoothstep(th - 0.10, th + 0.10, field);
                glowColor = half3(1.0, 0.68, 0.28);
                glowAmount = 3.0 * mask * (1.0 - mask) * env * 0.55;
            } else if (m < 12.5) {
                // 12. GLITCH WAVE: horizontal scanline slice sweep
                float band = floor(uv.y * 12.0);
                float sign = mod(band, 2.0) < 1.0 ? 1.0 : -0.6;
                float offset = sign * (0.04 + 0.08 * inten) * env;
                float th = p * 1.25 - 0.12;
                mask = 1.0 - smoothstep(th - 0.05, th + 0.05, uv.x - offset);
                float2 disp = float2(offset * 0.4, 0.0);
                uvPrev = clamp(uv + disp, 0.0, 1.0);
                uvNext = clamp(uv - disp, 0.0, 1.0);
                glowColor = half3(0.45, 0.90, 1.0);
                glowAmount = 2.8 * mask * (1.0 - mask) * env * 0.45;
            } else if (m < 13.5) {
                // 13. DIAMOND MORPH: expanding Manhattan-distance prism
                float d = abs(uv.x - 0.5) + abs(uv.y - 0.5);
                float th = p * 1.16;
                mask = 1.0 - smoothstep(th - 0.09, th + 0.09, d);
                glowColor = half3(0.55, 0.90, 1.0);
                glowAmount = 4.2 * mask * (1.0 - mask) * env * 0.65;
            } else if (m < 14.5) {
                // 14. SPIRAL WIPE: 3-lobe curled spiral sweep
                float a = atan(centered.y, centered.x);
                float d = length(centered);
                float maxR = length(float2(aspect * 0.5, 0.5)) * 1.25;
                float lobes = 1.0 + cos((a + p * (2.5 + 3.0 * inten)) * 3.0) * (0.12 + 0.10 * min(inten, 1.2));
                float th = p * maxR * 1.3;
                mask = 1.0 - smoothstep(th - 0.12, th + 0.12, d / max(lobes, 0.45));
                glowColor = half3(0.75, 0.55, 1.0);
                glowAmount = 3.0 * mask * (1.0 - mask) * env * 0.45;
            } else if (m < 15.5) {
                // 15. BUBBLE RISE: merging floating circles rising upward
                float lift = p * (0.12 + 0.14 * inten);
                float d1 = length(uv - float2(0.25, 0.78 - lift));
                float d2 = length(uv - float2(0.52, 0.60 - lift));
                float d3 = length(uv - float2(0.78, 0.74 - lift));
                float d4 = length(uv - float2(0.42, 0.35 - lift * 0.7));
                float d5 = length(uv - float2(0.68, 0.32 - lift * 0.7));
                float dMin = min(min(min(d1, d2), min(d3, d4)), d5);
                float th = p * 1.15;
                mask = 1.0 - smoothstep(th - 0.08, th + 0.08, dMin);
                glowColor = half3(0.60, 0.92, 1.0);
                glowAmount = 3.8 * mask * (1.0 - mask) * env * 0.6;
            } else if (m < 16.5) {
                // 16. WIND DRIFT: silky horizontal breeze
                float wave = sin(uv.y * 14.0 + p * 6.0) * 0.08 * env * inten;
                float edge = uv.x + wave;
                float th = p * 1.32 - 0.16;
                mask = 1.0 - smoothstep(th - 0.12, th + 0.12, edge);
                uvPrev = clamp(uv + float2(wave * 0.45, 0.0), 0.0, 1.0);
                uvNext = clamp(uv - float2(wave * 0.35, 0.0), 0.0, 1.0);
                glowColor = half3(0.92, 0.95, 1.0);
                glowAmount = 2.8 * mask * (1.0 - mask) * env * 0.45;
            } else if (m < 17.5) {
                // 17. STARBURST: five-point radiant star
                float a = atan(centered.y, centered.x);
                float d = length(centered);
                float maxR = length(float2(aspect * 0.5, 0.5)) * 1.25;
                float star = 1.0 + cos((a + p * (0.8 + 1.4 * inten)) * 5.0) * (0.24 + 0.16 * min(inten, 1.0));
                float th = p * maxR * 1.65;
                mask = 1.0 - smoothstep(th - 0.10, th + 0.10, d / max(star, 0.32));
                glowColor = half3(1.0, 0.85, 0.35);
                glowAmount = 4.2 * mask * (1.0 - mask) * env * 0.65;
            } else if (m < 18.5) {
                // 18. CHECKER MELT: undulating tile grid
                float2 cell = floor(uv * float2(6.0, 5.0));
                float delay = ((cell.x + cell.y) / 11.0) * 0.50;
                float localP = clamp((p - delay) / 0.42, 0.0, 1.0);
                mask = smoothstep(0.0, 1.0, localP);
                float2 disp = float2(0.0, sin(uv.x * 16.0 + p * 6.0) * 0.025 * env * inten);
                uvPrev = clamp(uv + disp, 0.0, 1.0);
                uvNext = clamp(uv - disp, 0.0, 1.0);
                glowColor = half3(0.95, 0.35, 0.40);
                glowAmount = 2.6 * mask * (1.0 - mask) * env * 0.45;
            } else if (m < 19.5) {
                // 19. MELTING DRIP: paint drips sliding downward from top edge
                float col = sin(uv.x * 24.0) * 0.16 + sin(uv.x * 42.0 + 1.3) * 0.09 + cos(uv.x * 11.0) * 0.11;
                float th = p * 1.56 - 0.28;
                mask = 1.0 - smoothstep(th - 0.08, th + 0.08, uv.y + col * (0.35 + 0.65 * env) * inten);
                float2 disp = float2(0.0, -0.08 * env * (0.5 + abs(col) * 2.0)) * inten;
                uvPrev = clamp(uv - disp * 0.6, 0.0, 1.0);
                uvNext = clamp(uv + disp * 0.4, 0.0, 1.0);
                glowColor = half3(0.98, 0.90, 0.95);
                glowAmount = 3.2 * mask * (1.0 - mask) * env * 0.48;
            } else {
                // 20. PORTAL ZOOM: curved radial lens zoom pull
                float d = length(centered);
                float lens = d * d * 0.55 * env * inten;
                float zPrev = 1.0 - 0.25 * p * min(inten, 1.4);
                float zNext = 1.0 + 0.25 * (1.0 - p) * min(inten, 1.4);
                float2 zoomedPrev = clamp(float2(centered.x * zPrev / aspect + 0.5, centered.y * zPrev + 0.5), 0.0, 1.0);
                float2 zoomedNext = clamp(float2(centered.x * zNext / aspect + 0.5, centered.y * zNext + 0.5), 0.0, 1.0);
                uvPrev = clamp(zoomedPrev - centered * lens, 0.0, 1.0);
                uvNext = clamp(zoomedNext + centered * lens * 0.5, 0.0, 1.0);
                float maxR = length(float2(aspect * 0.5, 0.5)) * 1.2;
                float th = p * maxR;
                mask = 1.0 - smoothstep(th - 0.16, th + 0.16, d);
                glowColor = half3(0.45, 0.65, 1.0);
                glowAmount = 4.0 * mask * (1.0 - mask) * env * 0.62;
            }

            half4 colPrev = uPrev.eval(coverSample(uvPrev, safeSize, uPrevSize));
            half4 colNext = uNext.eval(coverSample(uvNext, safeSize, uNextSize));
            half4 mixed = mix(colPrev, colNext, clamp(mask, 0.0, 1.0));
            mixed.rgb = clamp(mixed.rgb + glowColor * half(glowAmount * (0.4 + 0.6 * inten) * uGlowEnabled), 0.0, 1.0);
            mixed.a = 1.0;
            return mixed;
        }
    """
}
