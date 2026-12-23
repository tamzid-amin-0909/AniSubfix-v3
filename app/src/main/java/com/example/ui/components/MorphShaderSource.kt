package com.example.ui.components

import android.os.Build
import androidx.annotation.RequiresApi

/**
 * AGSL shader sources for all 20 distinct Framer-inspired morphing transitions
 * (1 = Love Heart, 2 = Liquid Wave, 3 = Lava Flow, ... 20 = Portal Zoom).
 *
 * Uses `float uMode` instead of `int` for maximum GPU driver compatibility across Android 13–17.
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

        float liquidNoise(float2 uv, float phase) {
            float w1 = sin(uv.y * 10.5 + phase * 5.2 + cos(uv.x * 7.8 - phase * 3.1) * 1.15);
            float w2 = cos(uv.x * 11.8 - phase * 4.4 + sin(uv.y * 8.4 + phase * 2.9) * 0.95);
            float w3 = sin((uv.x + uv.y) * 9.0 + phase * 3.7);
            return w1 * 0.45 + w2 * 0.35 + w3 * 0.20;
        }

        float heartSdf(float2 q) {
            // Centered heart field; negative inside the heart.
            q.x = abs(q.x);
            float x2 = q.x * q.x;
            float y = q.y + 0.14;
            float a = x2 + y * y - 1.0;
            return a * a * a - x2 * y * y * y;
        }

        float starDistance(float2 c, float angle) {
            float r = length(c);
            float theta = atan(c.y, c.x) + angle;
            float lobe = 0.62 + 0.38 * cos(theta * 5.0);
            return r / max(lobe, 0.2);
        }

        half4 main(float2 fragCoord) {
            float2 safeSize = max(uSize, float2(1.0, 1.0));
            float2 uv = clamp(fragCoord / safeSize, 0.0, 1.0);
            float aspect = safeSize.x / safeSize.y;
            float2 centered = float2((uv.x - 0.5) * aspect, uv.y - 0.5);
            float p = clamp(uProgress, 0.0, 1.0);
            float env = sin(p * 3.14159265);
            float m = uMode;
            float inten = clamp(uIntensity, 0.0, 2.0);

            float2 uvPrev = uv;
            float2 uvNext = uv;
            float mask = p;
            half3 glowColor = half3(0.10, 0.11, 0.14);
            float glowAmount = 0.0;

            float n = liquidNoise(uv, p);
            float n2 = liquidNoise(uv.yx + float2(0.37, 0.19), p + 0.45);

            if (m < 1.5) {
                // 1. LOVE HEART: organic expanding pulsing heart reveal with warm rosy sheen
                float pulse = 1.0 + sin(p * 12.566) * 0.06 * env;
                float scale = max(p * 2.55 * pulse, 0.01);
                float2 q = float2(centered.x, -centered.y) / scale * 1.45;
                q += float2(n, n2) * 0.08 * env;
                float hd = heartSdf(q);
                mask = (1.0 - smoothstep(-0.22, 0.22, hd)) * smoothstep(0.0, 0.12, p);
                if (p > 0.92) { mask = mix(mask, 1.0, (p - 0.92) / 0.08); }
                float2 dir = centered / max(length(centered), 0.08);
                float2 disp = dir * (0.04 * env * inten) + float2(n, n2) * (0.025 * env * inten);
                uvPrev = clamp(uv + disp * p, 0.0, 1.0);
                uvNext = clamp(uv - disp * (1.0 - p), 0.0, 1.0);
                glowColor = half3(0.95, 0.25, 0.48);
                glowAmount = 3.8 * mask * (1.0 - mask) * env * 0.65;
            } else if (m < 2.5) {
                // 2. LIQUID WAVE (Framer LiquidImageMorph)
                float2 disp = float2(n, n2) * (0.075 * inten * env);
                uvPrev = clamp(uv + disp * (0.4 + 0.9 * p), 0.0, 1.0);
                uvNext = clamp(uv - disp * (0.4 + 0.9 * (1.0 - p)), 0.0, 1.0);
                float front = uv.x * 0.52 + uv.y * 0.48 + n * 0.19;
                float th = p * 1.76 - 0.38;
                mask = 1.0 - smoothstep(th - 0.18, th + 0.18, front);
                glowAmount = 4.0 * mask * (1.0 - mask) * env;
            } else if (m < 3.5) {
                // 3. LAVA FLOW: thick rising molten blobs with warm amber rim
                float blob = sin(uv.x * 7.5 + sin(uv.y * 4.5 + p * 4.0) * 1.4) * 0.16
                           + cos(uv.x * 13.0 - p * 3.0) * 0.07;
                float th = p * 1.56 - 0.28;
                float yInv = 1.0 - uv.y + blob;
                mask = 1.0 - smoothstep(th - 0.11, th + 0.11, yInv);
                float2 disp = float2(n * 0.04, -0.09 * env) * inten;
                uvPrev = clamp(uv + disp * p, 0.0, 1.0);
                uvNext = clamp(uv - disp * (1.0 - p) * 0.5, 0.0, 1.0);
                glowColor = half3(1.0, 0.42, 0.10);
                glowAmount = 4.2 * mask * (1.0 - mask) * env * 0.72;
            } else if (m < 4.5) {
                // 4. WATER RIPPLE: concentric rings radiating from center
                float d = length(centered);
                float ripple = sin(d * 30.0 - p * 14.0) * 0.032 * env * inten;
                float2 dir = centered / max(d, 0.01);
                uvPrev = clamp(uv + dir * ripple * (1.0 + p), 0.0, 1.0);
                uvNext = clamp(uv - dir * ripple * (2.0 - p), 0.0, 1.0);
                float maxR = length(float2(aspect * 0.5, 0.5)) * 1.25;
                float th = p * maxR;
                mask = 1.0 - smoothstep(th - 0.16, th + 0.16, d + ripple * 1.5);
                glowColor = half3(0.45, 0.80, 1.0);
                glowAmount = 3.6 * mask * (1.0 - mask) * env * 0.6;
            } else if (m < 5.5) {
                // 5. VORTEX SWIRL: twisting whirlpool distortion
                float d = length(centered);
                float twist = (1.0 - smoothstep(0.0, 1.1, d)) * 4.5 * env * inten;
                float sA = sin(twist);
                float cA = cos(twist);
                float2 rot = float2(centered.x * cA - centered.y * sA, centered.x * sA + centered.y * cA);
                float2 swUv = clamp(float2(rot.x / aspect + 0.5, rot.y + 0.5), 0.0, 1.0);
                uvPrev = mix(uv, swUv, p);
                uvNext = mix(swUv, uv, p);
                mask = smoothstep(0.15, 0.85, p + (0.5 - d) * 0.4 * env);
                glowColor = half3(0.65, 0.45, 1.0);
                glowAmount = 0.25 * env;
            } else if (m < 6.5) {
                // 6. LIQUID GLASS: refracted diagonal prism facets
                float facet = sin((uv.x * 16.0 - uv.y * 12.0) + p * 6.0);
                float2 disp = float2(facet * 0.05, -facet * 0.03) * env * inten;
                uvPrev = clamp(uv + disp, 0.0, 1.0);
                uvNext = clamp(uv - disp, 0.0, 1.0);
                float band = uv.x * 0.7 - uv.y * 0.3 + 0.3 + facet * 0.06;
                float th = p * 1.7 - 0.35;
                mask = 1.0 - smoothstep(th - 0.14, th + 0.14, band);
                glowColor = half3(0.85, 0.95, 1.0);
                glowAmount = 4.5 * mask * (1.0 - mask) * env * 0.65;
            } else if (m < 7.5) {
                // 7. INK BLEED: multi-origin organic watercolor bloom
                float d1 = length(centered) + n * 0.22;
                float d2 = length(centered - float2(0.35 * aspect, -0.22)) + n2 * 0.18;
                float d3 = length(centered + float2(0.32 * aspect, 0.20)) + n * 0.18;
                float dMin = min(d1, min(d2, d3));
                float th = p * 1.35 - 0.08;
                mask = 1.0 - smoothstep(th - 0.14, th + 0.14, dMin);
                float2 disp = float2(n2, n) * 0.035 * env * inten;
                uvPrev = clamp(uv + disp, 0.0, 1.0);
                uvNext = clamp(uv - disp, 0.0, 1.0);
                glowColor = half3(0.04, 0.04, 0.08);
                glowAmount = 0.0;
            } else if (m < 8.5) {
                // 8. PIXEL MELT: dissolving mosaic blocks dripping downward
                float2 grid = floor(uv * float2(18.0, 12.0));
                float rnd = hash21(grid);
                float blockUvY = (grid.y + 0.5) / 12.0;
                float shift = (p * 1.6 - rnd * 0.5 - (1.0 - blockUvY) * 0.3);
                mask = smoothstep(-0.08, 0.12, shift);
                float pixelAmt = 0.035 * env * inten;
                float2 snap = floor(uv / max(pixelAmt, 0.004)) * max(pixelAmt, 0.004);
                uvPrev = clamp(mix(uv, snap, env * 0.65), 0.0, 1.0);
                uvNext = clamp(mix(uv, snap, env * 0.45), 0.0, 1.0);
                glowColor = half3(0.30, 0.90, 0.85);
                glowAmount = 2.5 * mask * (1.0 - mask) * env * 0.4;
            } else if (m < 9.5) {
                // 9. WAVE CURTAIN: center-parting undulating silk curtains
                float dx = abs(uv.x - 0.5) * 2.0;
                float fold = sin(uv.y * 12.0 + p * 6.0) * 0.08;
                float th = p * 1.38 - 0.1;
                mask = 1.0 - smoothstep(th - 0.12, th + 0.12, dx + fold);
                uvPrev = clamp(uv + float2((uv.x < 0.5 ? -1.0 : 1.0) * 0.10 * env, fold * 0.4 * env), 0.0, 1.0);
                uvNext = clamp(uv + float2(fold * 0.25 * env, 0.0), 0.0, 1.0);
                glowColor = half3(0.95, 0.85, 0.65);
                glowAmount = 3.2 * mask * (1.0 - mask) * env * 0.5;
            } else if (m < 10.5) {
                // 10. RADIAL BLOOM: petal-lobed floral iris burst
                float d = length(centered);
                float ang = atan(centered.y, centered.x);
                float petals = 1.0 + 0.26 * cos(ang * 7.0 + p * 4.5);
                float maxR = length(float2(aspect * 0.5, 0.5)) * 1.35;
                float th = p * maxR * 1.1;
                mask = 1.0 - smoothstep(th - 0.15, th + 0.15, d / max(petals, 0.4));
                float2 dir = centered / max(d, 0.01);
                uvNext = clamp(uv - dir * 0.06 * (1.0 - p) * inten, 0.0, 1.0);
                glowColor = half3(1.0, 0.62, 0.78);
                glowAmount = 3.6 * mask * (1.0 - mask) * env * 0.6;
            } else if (m < 11.5) {
                // 11. HEAT HAZE: rising vertical mirage shimmer
                float hWave = sin(uv.y * 28.0 - p * 16.0 + uv.x * 6.0) * 0.032 * env * inten;
                uvPrev = clamp(uv + float2(hWave, -0.04 * p * env), 0.0, 1.0);
                uvNext = clamp(uv - float2(hWave * 0.8, -0.04 * (1.0 - p) * env), 0.0, 1.0);
                float th = p * 1.48 - 0.24;
                mask = 1.0 - smoothstep(th - 0.22, th + 0.22, 1.0 - uv.y + hWave * 2.5);
                glowColor = half3(1.0, 0.68, 0.28);
                glowAmount = 3.0 * mask * (1.0 - mask) * env * 0.55;
            } else if (m < 12.5) {
                // 12. GLITCH WAVE: horizontal scanline wave slices + RGB split
                float row = floor(uv.y * 24.0);
                float jitter = (hash21(float2(row, floor(p * 12.0))) - 0.5) * 0.18 * env * inten;
                uvPrev = clamp(float2(uv.x + jitter, uv.y), 0.0, 1.0);
                uvNext = clamp(float2(uv.x - jitter * 0.7, uv.y), 0.0, 1.0);
                float bandMask = p * 1.4 - 0.2 + jitter * 1.2;
                mask = 1.0 - smoothstep(bandMask - 0.1, bandMask + 0.1, uv.x);
                half rN = uNext.eval(coverSample(clamp(uvNext + float2(0.025 * env, 0.0), 0.0, 1.0), safeSize, uNextSize)).r;
                half bN = uNext.eval(coverSample(clamp(uvNext - float2(0.025 * env, 0.0), 0.0, 1.0), safeSize, uNextSize)).b;
                half4 cP = uPrev.eval(coverSample(uvPrev, safeSize, uPrevSize));
                half4 cN = uNext.eval(coverSample(uvNext, safeSize, uNextSize));
                cN = half4(mix(cN.rgb, half3(rN, cN.g, bN), half(0.65 * env)), cN.a);
                return mix(cP, cN, mask);
            } else if (m < 13.5) {
                // 13. DIAMOND MORPH: crisp expanding diamond prism
                float manhattan = abs(centered.x) + abs(centered.y) + n * 0.06 * env;
                float maxD = (aspect * 0.5 + 0.5) * 1.15;
                float th = p * maxD;
                mask = 1.0 - smoothstep(th - 0.12, th + 0.12, manhattan);
                float2 disp = float2(centered.x, centered.y) * 0.06 * env * inten;
                uvPrev = clamp(uv + disp, 0.0, 1.0);
                uvNext = clamp(uv - disp * 0.5, 0.0, 1.0);
                glowColor = half3(0.55, 0.90, 1.0);
                glowAmount = 4.2 * mask * (1.0 - mask) * env * 0.65;
            } else if (m < 14.5) {
                // 14. SPIRAL WIPE: logarithmic angular sweep
                float d = length(centered);
                float ang = (atan(centered.y, centered.x) + 3.14159265) / 6.2831853;
                float spiral = fract(ang + d * 0.85);
                float th = p * 1.32 - 0.16;
                mask = 1.0 - smoothstep(th - 0.14, th + 0.14, spiral * 0.8 + d * 0.25);
                float sA = sin(0.6 * env * inten);
                float cA = cos(0.6 * env * inten);
                float2 rc = float2(centered.x * cA - centered.y * sA, centered.x * sA + centered.y * cA);
                uvPrev = clamp(float2(rc.x / aspect + 0.5, rc.y + 0.5), 0.0, 1.0);
                glowColor = half3(0.75, 0.55, 1.0);
                glowAmount = 3.0 * mask * (1.0 - mask) * env * 0.45;
            } else if (m < 15.5) {
                // 15. BUBBLE RISE: buoyant circular bubble pockets rising and merging
                float2 cellUv = fract(uv * float2(6.0, 5.0) + float2(0.0, p * 1.6));
                float2 cellId = floor(uv * float2(6.0, 5.0) + float2(0.0, p * 1.6));
                float rnd = hash21(cellId);
                float dCell = length(cellUv - float2(0.5 + (rnd - 0.5) * 0.25, 0.5));
                float radius = max(p * 1.15 - rnd * 0.35 + (1.0 - uv.y) * 0.18, 0.0);
                mask = 1.0 - smoothstep(radius - 0.12, radius + 0.12, dCell);
                if (p > 0.88) { mask = mix(mask, 1.0, (p - 0.88) / 0.12); }
                float2 disp = (cellUv - 0.5) * 0.05 * env * inten;
                uvNext = clamp(uv - disp, 0.0, 1.0);
                glowColor = half3(0.60, 0.92, 1.0);
                glowAmount = 3.8 * mask * (1.0 - mask) * env * 0.6;
            } else if (m < 16.5) {
                // 16. WIND DRIFT: silky horizontal streaks sweeping left-to-right
                float streak = sin(uv.y * 22.0 + p * 3.0) * 0.08 + sin(uv.y * 46.0 - p * 5.0) * 0.03;
                uvPrev = clamp(uv + float2(0.10 * p * env + streak * 0.4 * env, 0.0), 0.0, 1.0);
                uvNext = clamp(uv - float2(0.10 * (1.0 - p) * env - streak * 0.3 * env, 0.0), 0.0, 1.0);
                float th = p * 1.56 - 0.28;
                mask = 1.0 - smoothstep(th - 0.20, th + 0.20, uv.x + streak);
                glowColor = half3(0.92, 0.95, 1.0);
                glowAmount = 2.8 * mask * (1.0 - mask) * env * 0.45;
            } else if (m < 17.5) {
                // 17. STARBURST: 5-point soft radiant star expanding from center
                float sd = starDistance(centered, p * 1.8);
                float maxR = length(float2(aspect * 0.5, 0.5)) * 2.1;
                float th = p * maxR;
                mask = 1.0 - smoothstep(th - 0.18, th + 0.18, sd);
                float2 dir = centered / max(length(centered), 0.02);
                uvNext = clamp(uv - dir * 0.05 * (1.0 - p) * inten, 0.0, 1.0);
                glowColor = half3(1.0, 0.85, 0.35);
                glowAmount = 4.2 * mask * (1.0 - mask) * env * 0.65;
            } else if (m < 18.5) {
                // 18. CHECKER MELT: undulating staggered liquid tiles
                float2 tile = floor(uv * float2(8.0, 6.0));
                float checker = mod(tile.x + tile.y, 2.0);
                float diag = (tile.x / 8.0 + tile.y / 6.0) * 0.5;
                float delay = diag * 0.48 + checker * 0.16;
                float localP = clamp((p - delay * 0.72) / 0.52, 0.0, 1.0);
                mask = smoothstep(0.0, 1.0, localP + n * 0.18 * env);
                float2 disp = float2(n, n2) * 0.03 * env * inten;
                uvPrev = clamp(uv + disp, 0.0, 1.0);
                uvNext = clamp(uv - disp, 0.0, 1.0);
                glowColor = half3(0.95, 0.35, 0.40);
                glowAmount = 2.6 * mask * (1.0 - mask) * env * 0.45;
            } else if (m < 19.5) {
                // 19. MELTING DRIP: paint drips sliding downward from top edge
                float col = sin(uv.x * 24.0) * 0.16 + sin(uv.x * 42.0 + 1.3) * 0.09 + cos(uv.x * 11.0) * 0.11;
                float th = p * 1.66 - 0.33;
                mask = 1.0 - smoothstep(th - 0.08, th + 0.08, uv.y + col * (0.4 + 0.6 * env));
                float2 disp = float2(0.0, -0.09 * env * (0.5 + abs(col) * 2.0)) * inten;
                uvPrev = clamp(uv - disp * 0.6, 0.0, 1.0);
                uvNext = clamp(uv + disp * 0.4, 0.0, 1.0);
                glowColor = half3(0.98, 0.90, 0.95);
                glowAmount = 3.2 * mask * (1.0 - mask) * env * 0.48;
            } else {
                // 20. PORTAL ZOOM: curved radial lens zoom pull
                float d = length(centered);
                float lens = d * d * 0.65 * env * inten;
                float2 zoomedPrev = clamp(float2(centered.x * (1.0 - 0.38 * p) / aspect + 0.5, centered.y * (1.0 - 0.38 * p) + 0.5), 0.0, 1.0);
                float2 zoomedNext = clamp(float2(centered.x * (1.38 - 0.38 * p) / aspect + 0.5, centered.y * (1.38 - 0.38 * p) + 0.5), 0.0, 1.0);
                uvPrev = clamp(zoomedPrev - centered * lens, 0.0, 1.0);
                uvNext = clamp(zoomedNext + centered * lens * 0.5, 0.0, 1.0);
                float maxR = length(float2(aspect * 0.5, 0.5)) * 1.25;
                float th = p * maxR;
                mask = 1.0 - smoothstep(th - 0.24, th + 0.24, d);
                glowColor = half3(0.45, 0.65, 1.0);
                glowAmount = 4.0 * mask * (1.0 - mask) * env * 0.62;
            }

            half4 colPrev = uPrev.eval(coverSample(uvPrev, safeSize, uPrevSize));
            half4 colNext = uNext.eval(coverSample(uvNext, safeSize, uNextSize));
            half4 mixed = mix(colPrev, colNext, clamp(mask, 0.0, 1.0));
            mixed.rgb = clamp(mixed.rgb + glowColor * half(glowAmount * inten), 0.0, 1.0);
            return mixed;
        }
    """
}
