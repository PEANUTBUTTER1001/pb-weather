package com.pbweather.weather.ui.home

/**
 * AGSL v2 for the hero, split by cost:
 * - [SKY]: cheap full-resolution base (day/twilight/night tint, sun glow behind the weather symbol, stars).
 * - [CLOUDS]: domain-warped fbm with sun-side rim light, rendered into a reduced-resolution layer.
 * - [OVERLAY]: full-resolution rain/snow depth layers, humidity fog, text shields and the bottom fade.
 * Weights arrive as continuous uniforms from [HeroScene], so weather changes blend instead of cutting.
 * No branch flashes: star twinkle stays below 0.2 Hz (WCAG 2.3.1).
 */
internal object HeroShaderSource {
    const val MAX_SHIELDS = 16

    private const val NOISE = """
        float hash21(float2 p) {
            p = fract(p * float2(123.34, 456.21));
            p += dot(p, p + 45.32);
            return fract(p.x * p.y);
        }

        float valueNoise(float2 p) {
            float2 i = floor(p);
            float2 f = fract(p);
            f = f * f * (3.0 - 2.0 * f);
            float a = hash21(i);
            float b = hash21(i + float2(1.0, 0.0));
            float c = hash21(i + float2(0.0, 1.0));
            float d = hash21(i + float2(1.0, 1.0));
            return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
        }
    """

    val SKY = """
        uniform float2 uResolution;
        uniform float uTime;
        uniform float uSun;
        uniform float uCloud;
        uniform float uElevation;
        uniform float uDark;
        uniform float2 uSunUv;
        layout(color) uniform half4 uTopColor;
        layout(color) uniform half4 uBottomColor;
        $NOISE

        half4 main(float2 fragCoord) {
            float2 res = max(uResolution, float2(1.0, 1.0));
            float2 uv = fragCoord / res;
            float aspect = res.x / res.y;
            float3 col = mix(float3(uTopColor.rgb), float3(uBottomColor.rgb), pow(clamp(uv.y, 0.0001, 1.0), 0.92));

            float day = smoothstep(-6.0, 8.0, uElevation);
            float night = 1.0 - smoothstep(-12.0, -3.0, uElevation);
            float tw = (uElevation - 1.0) / 7.0;
            float twilight = exp(-tw * tw);
            float clearSky = 1.0 - uCloud * 0.8;

            float3 warm = (uDark > 0.5) ? float3(0.55, 0.30, 0.24) : float3(1.0, 0.78, 0.58);
            float bandY = (uv.y - 0.55) * 2.4;
            float band = exp(-bandY * bandY);
            col = mix(col, warm, twilight * band * clearSky * ((uDark > 0.5) ? 0.28 : 0.22));
            float3 nightTint = (uDark > 0.5) ? float3(0.03, 0.06, 0.14) : float3(0.74, 0.80, 0.90);
            col = mix(col, nightTint, night * (1.0 - uv.y) * ((uDark > 0.5) ? 0.35 : 0.14));

            // Sun glow sits behind the weather symbol; its strength follows the real sun height.
            float2 d = (uv - uSunUv) * float2(aspect, 1.0);
            float r = length(d);
            float sunAmount = uSun * day;
            float3 sunCol = mix(float3(1.0, 0.93, 0.76), warm, twilight * 0.7);
            float halo = exp(-r * 3.2);
            float angle = atan(d.y, d.x + 0.0001) + uTime * 0.03;
            float ray = 0.5 + 0.5 * cos(angle * 7.0);
            float rays = ray * ray * ray * exp(-r * 2.4) * smoothstep(0.02, 0.1, r);
            col += sunCol * sunAmount * (halo * ((uDark > 0.5) ? 0.22 : 0.30) + rays * 0.07);

            // Stars on clear nights (dark theme only; a light page has no night sky to show them on).
            float starVis = night * clamp(1.0 - uCloud * 1.2, 0.0, 1.0) * step(0.5, uDark);
            if (starVis > 0.01) {
                float2 cell = floor(fragCoord / 11.0);
                float h = hash21(cell);
                float2 pos = (cell + float2(hash21(cell + 3.1), hash21(cell + 7.7))) * 11.0;
                float twinkle = 0.8 + 0.2 * sin(uTime * 0.9 + h * 40.0);
                float star = step(0.94, h) * smoothstep(1.0, 0.0, length(fragCoord - pos)) * twinkle * (1.0 - uv.y);
                col += float3(0.9, 0.93, 1.0) * star * starVis * 0.8;
            }
            return half4(half3(clamp(col, 0.0, 1.0)), 1.0);
        }
    """.trimIndent()

    val CLOUDS = """
        uniform float2 uResolution;
        uniform float uTime;
        uniform float uCloud;
        uniform float uRain;
        uniform float uWindX;
        uniform float uWindSpeed;
        uniform float uDark;
        uniform float uDetail;
        uniform float2 uSunUv;
        $NOISE

        float fbm(float2 p, int octaves) {
            float sum = 0.0;
            float amp = 0.52;
            for (int i = 0; i < 5; i++) {
                if (i >= octaves) {
                    break;
                }
                sum += amp * valueNoise(p);
                p = p * 2.03 + float2(19.3, 7.1);
                amp *= 0.5;
            }
            return sum;
        }

        // One parallax layer: domain-warped fbm thresholded into distinct cumulus shapes with a sun-side lit top.
        float2 cloudLayer(float2 uv, float aspect, float2 scale, float speed, float seed, float cover, int octaves) {
            float2 p = float2(uv.x * aspect, uv.y) * scale + float2(seed, seed * 0.37);
            p.x -= uTime * speed;
            float2 q = float2(fbm(p + float2(0.0, uTime * 0.02), 3), fbm(p + float2(5.2, 1.3) - float2(uTime * 0.015, 0.0), 3));
            float2 w = p + 0.6 * q;
            float n = fbm(w, octaves);
            float threshold = 0.72 - cover * 0.38;
            float density = smoothstep(threshold, threshold + 0.14, n);
            float2 toSun = normalize(uSunUv - uv + float2(0.0001, 0.0001)) * 0.07 * scale;
            float lit = clamp((n - fbm(w + toSun, 3)) * 6.0 + 0.55, 0.0, 1.0);
            return float2(density, lit);
        }

        half4 main(float2 fragCoord) {
            if (uCloud < 0.01) {
                return half4(0.0);
            }
            float2 res = max(uResolution, float2(1.0, 1.0));
            float2 uv = fragCoord / res;
            float aspect = res.x / res.y;
            int octaves = (uDetail > 0.5) ? 5 : 3;
            float dir = (uWindX < -0.05) ? -1.0 : 1.0;
            // Near clouds cross the hero in about 20 s (faster with wind); far ones lag behind for depth.
            float2 far = cloudLayer(uv, aspect, float2(2.4, 3.6), (0.02 + uWindSpeed * 0.04) * dir, 13.7, uCloud * 0.85, 3);
            float2 near = cloudLayer(uv, aspect, float2(1.15, 1.7), (0.05 + uWindSpeed * 0.1) * dir, 3.1, uCloud, octaves);

            float storm = clamp(uRain * 1.2, 0.0, 1.0);
            float3 litCol = (uDark > 0.5) ? float3(0.40, 0.46, 0.56) : float3(1.0, 1.0, 1.0);
            float3 shadeCol = (uDark > 0.5)
                ? mix(float3(0.18, 0.21, 0.27), float3(0.12, 0.14, 0.19), storm)
                : mix(float3(0.60, 0.65, 0.73), float3(0.48, 0.53, 0.61), storm);
            litCol = mix(litCol, shadeCol, storm * 0.35);
            float lower = mix(1.0, 0.6, smoothstep(0.45, 1.0, uv.y));

            float farA = far.x * 0.45 * lower;
            float3 farCol = mix(mix(shadeCol, litCol, far.y), litCol, 0.35);
            float nearA = near.x * 0.92 * lower;
            float3 nearCol = mix(shadeCol, litCol, smoothstep(0.15, 0.95, near.y));
            float3 c = farCol * farA;
            float a = farA;
            c = nearCol * nearA + c * (1.0 - nearA);
            a = nearA + a * (1.0 - nearA);
            return half4(half3(clamp(c, 0.0, 1.0)), a);
        }
    """.trimIndent()

    val OVERLAY = """
        uniform float2 uResolution;
        uniform float uTime;
        uniform float uRain;
        uniform float uSnow;
        uniform float uFog;
        uniform float uCloud;
        uniform float uWindX;
        uniform float uWindSpeed;
        uniform float uDark;
        uniform float uDetail;
        uniform float uFeather;
        uniform float uShieldCount;
        uniform float4 uShields[$MAX_SHIELDS];
        layout(color) uniform half4 uBottomColor;
        layout(color) uniform half4 uAccentColor;
        $NOISE

        float rainLayer(float2 p, float t, float seed, float cols, float rows, float speed, float width, float chance) {
            p = float2(p.x * cols, p.y * rows - t * speed);
            float2 id = floor(p);
            float2 gv = fract(p) - 0.5;
            float rnd = hash21(id + seed);
            float dx = abs(gv.x - (rnd - 0.5) * 0.55);
            float dy = abs(gv.y - (fract(rnd * 17.3) - 0.5) * 0.35);
            return smoothstep(width, 0.0, dx) * smoothstep(0.42, 0.02, dy) * step(1.0 - chance, fract(rnd * 7.13));
        }

        float snowLayer(float2 p, float t, float seed, float grid, float fall, float radius, float soft, float chance) {
            p = p * grid;
            p.y -= t * fall;
            float2 id = floor(p);
            float2 gv = fract(p) - 0.5;
            float rnd = hash21(id + seed);
            float sway = sin(t * 0.7 + rnd * 6.2831) * 0.22;
            float2 offset = float2((rnd - 0.5) * 0.5 + sway, (fract(rnd * 13.7) - 0.5) * 0.45);
            float r = radius * mix(0.7, 1.2, fract(rnd * 31.1));
            return smoothstep(r, r * soft, length(gv - offset)) * step(1.0 - chance, fract(rnd * 5.9));
        }

        float shield(float2 fragCoord) {
            float m = 0.0;
            for (int i = 0; i < $MAX_SHIELDS; i++) {
                if (float(i) >= uShieldCount) {
                    break;
                }
                float4 r = uShields[i];
                float2 d = max(r.xy - fragCoord, fragCoord - r.zw);
                float dist = length(max(d, float2(0.0, 0.0)));
                m = max(m, 1.0 - smoothstep(0.0, uFeather, dist));
            }
            return m;
        }

        half4 main(float2 fragCoord) {
            float2 res = max(uResolution, float2(1.0, 1.0));
            float2 uv = fragCoord / res;
            float aspect = res.x / res.y;
            float m = shield(fragCoord);
            float effects = max(max(uRain, uSnow), max(uFog, uCloud));

            // Base: bottom fade into the page plus text shields (replaces the old full-hero scrim).
            float fade = smoothstep(0.80, 1.0, uv.y) * 0.9;
            float shieldAlpha = m * ((uDark > 0.5) ? 0.34 : 0.22) * clamp(effects + 0.45, 0.0, 1.0);
            float a = max(fade, shieldAlpha);
            float3 c = float3(uBottomColor.rgb) * a;

            // Humidity fog and rain mist hug the lower hero and drift with the wind.
            float fogNoise = valueNoise(float2(uv.x * aspect * 1.2 - uTime * 0.01 * (1.0 + uWindSpeed * 3.0), uv.y * 2.0));
            float fogA = (uFog * (0.55 + 0.45 * fogNoise) + uRain * 0.25) * smoothstep(0.25, 0.95, uv.y) * 0.45 * (1.0 - 0.6 * m);
            float3 fogCol = (uDark > 0.5) ? float3(0.55, 0.60, 0.70) : float3(0.93, 0.95, 0.97);
            c = fogCol * fogA + c * (1.0 - fogA);
            a = fogA + a * (1.0 - fogA);

            float keep = 1.0 - 0.85 * m;
            float slant = 0.08 + uWindX * 0.35;
            float2 rp = float2(uv.x * aspect + uv.y * slant, uv.y);
            if (uRain > 0.01) {
                float chance = 0.25 + 0.6 * uRain;
                float r = rainLayer(rp, uTime, 1.1, 14.0, 3.0, 2.6 + uWindSpeed, 0.10, chance) * 0.55;
                r += rainLayer(rp, uTime, 4.7, 24.0, 5.0, 2.0 + uWindSpeed, 0.08, chance) * 0.38;
                if (uDetail > 0.5) {
                    r += rainLayer(rp, uTime, 8.3, 34.0, 7.5, 1.5 + uWindSpeed, 0.07, chance) * 0.24;
                }
                float3 rainCol = (uDark > 0.5) ? float3(0.70, 0.82, 1.0) : mix(float3(uAccentColor.rgb), float3(0.30, 0.45, 0.65), 0.6);
                float rA = clamp(r * ((uDark > 0.5) ? 0.42 : 0.34), 0.0, 0.5) * keep;
                c = rainCol * rA + c * (1.0 - rA);
                a = rA + a * (1.0 - rA);
            }
            if (uSnow > 0.01) {
                float chance = 0.3 + 0.55 * uSnow;
                float2 sp = float2(uv.x * aspect - uTime * (0.04 + uWindX * 0.25), uv.y);
                float s = snowLayer(sp, uTime, 7.9, 14.0, 0.55, 0.10, 0.35, chance) * 0.45;
                s += snowLayer(sp, uTime, 2.3, 9.0, 0.45, 0.13, 0.25, chance) * 0.65;
                if (uDetail > 0.5) {
                    s += snowLayer(sp, uTime, 12.4, 5.5, 0.38, 0.17, 0.05, chance * 0.8) * 0.5;
                }
                float sA = clamp(s * ((uDark > 0.5) ? 0.55 : 0.75), 0.0, 0.7) * keep;
                // On the light page pure white flakes vanish; a faint blue-grey keeps them readable.
                float3 snowCol = (uDark > 0.5) ? float3(1.0, 1.0, 1.0) : float3(0.80, 0.86, 0.94);
                c = snowCol * sA + c * (1.0 - sA);
                a = sA + a * (1.0 - sA);
            }
            return half4(half3(c), a);
        }
    """.trimIndent()
}
