package com.sundek.starfieldnextgen.render

internal const val STAR_VERTEX_SHADER = """
    attribute vec2 a_Position;
    attribute float a_PointSize;
    attribute vec4 a_Color;
    varying vec4 v_Color;
    void main() {
        gl_Position = vec4(a_Position, 0.0, 1.0);
        gl_PointSize = a_PointSize;
        v_Color = a_Color;
    }
"""

internal const val STAR_FRAGMENT_SHADER = """
    precision mediump float;
    uniform float u_WhiteCore;
    varying vec4 v_Color;
    void main() {
        vec2 uv = gl_PointCoord - vec2(0.5);
        float dist = length(uv) * 2.0;
        float core = 1.0 - smoothstep(0.0, 0.72, dist);
        float glow = pow(max(0.0, 1.0 - dist), 2.6);
        float alpha = (core * 0.86 + glow * 0.46) * v_Color.a;
        if (alpha < 0.008) discard;
        vec3 baseColor = mix(v_Color.rgb, vec3(1.0), core * u_WhiteCore);
        vec3 color = baseColor * (0.72 + glow * 0.68);
        gl_FragColor = vec4(color, alpha);
    }
"""

internal const val SUPERNOVA_VERTEX_SHADER = """
    attribute vec2 a_Position;
    attribute vec2 a_Uv;
    attribute vec4 a_Color;
    varying vec2 v_Uv;
    varying vec4 v_Color;
    void main() {
        gl_Position = vec4(a_Position, 0.0, 1.0);
        v_Uv = a_Uv;
        v_Color = a_Color;
    }
"""

internal const val SUPERNOVA_FRAGMENT_SHADER = """
    precision mediump float;
    uniform float u_Phase;
    uniform float u_Life;
    uniform float u_Wave;
    uniform float u_Seed;
    uniform float u_Quality;
    varying vec2 v_Uv;
    varying vec4 v_Color;

    float softLobe(vec2 point, vec2 center, vec2 scale) {
        vec2 d = (point - center) / scale;
        return 1.0 - smoothstep(0.12, 1.0, dot(d, d));
    }

    void main() {
        vec2 p = (v_Uv - vec2(0.5)) * 2.0;
        if (dot(p, p) > 1.0) discard;

        float blast = clamp(u_Phase, 0.0, 1.0);
        float life = clamp(u_Life, 0.0, 1.0);
        float grow = 1.0 - (1.0 - blast) * (1.0 - blast);
        float detail = clamp((u_Quality - 0.70) / 0.30, 0.0, 1.0);

        float rotation = u_Seed * 6.2831853;
        float cs = cos(rotation);
        float sn = sin(rotation);
        vec2 q = vec2(cs * p.x + sn * p.y, -sn * p.x + cs * p.y);
        float seedA = fract(u_Seed * 13.37);
        float seedB = fract(u_Seed * 31.91);
        float spread = mix(0.025, 0.20, grow);

        // Strongly overlapping feathered volumes keep the ejecta filled. There
        // is deliberately no annulus, outline, or angular starburst here.
        float center = softLobe(
            q,
            vec2((seedA - 0.5) * 0.035, (seedB - 0.5) * 0.030),
            vec2(0.64, 0.55)
        );
        float lobeA = softLobe(
            q,
            vec2(spread, 0.035 + (seedA - 0.5) * 0.07),
            vec2(0.54, 0.39)
        );
        float lobeB = softLobe(q, vec2(-spread * 0.66, spread * 0.72), vec2(0.43, 0.51));
        float lobeC = softLobe(q, vec2(-0.035, -spread * 1.04), vec2(0.37, 0.45));
        float empty = (1.0 - 0.82 * center)
            * (1.0 - 0.62 * lobeA)
            * (1.0 - 0.52 * lobeB)
            * (1.0 - (0.42 + detail * 0.06) * lobeC);
        float ejectaShape = 1.0 - empty;

        // Keep ignition compact. The reference motion is carried by the
        // expanding shock cloud, not a screen-filling opening flash.
        float flashEnvelope = 1.0 - smoothstep(0.02, 0.30, blast);
        float flashCore = softLobe(q, vec2(0.0), vec2(0.085, 0.085)) * flashEnvelope;
        float flashBloom = softLobe(q, vec2(0.0), vec2(0.22, 0.19)) * flashEnvelope;
        float ejectaEnvelope = smoothstep(0.05, 0.32, blast);
        float ejecta = ejectaShape * ejectaEnvelope;
        float waveMaturity = smoothstep(0.12, 0.95, clamp(u_Wave, 0.0, 1.0));
        // Dim a broad, asymmetric inner volume while retaining plenty
        // of filled material. The brighter remainder travels as a soft
        // broken wave instead of becoming a thin circular annulus.
        float innerCenter = softLobe(
            q,
            vec2((seedA - 0.5) * 0.025, (seedB - 0.5) * 0.022),
            vec2(0.43, 0.35)
        );
        float innerLobe = 0.72 * softLobe(
            q,
            vec2(spread * 0.34, 0.018 + (seedA - 0.5) * 0.035),
            vec2(0.30, 0.23)
        );
        float innerCloud = max(innerCenter, innerLobe);
        float waveBody = ejecta * (1.0 - 0.78 * waveMaturity * innerCloud);
        float waveFront = ejecta * (1.0 - 0.82 * innerCloud) * waveMaturity;
        float afterglow = softLobe(q, vec2(-0.015, 0.010), vec2(0.34, 0.30))
            * smoothstep(0.12, 0.50, blast)
            * mix(1.0, 0.32, waveMaturity);
        float haze = softLobe(q, vec2(0.018, -0.012), vec2(0.96, 0.84))
            * smoothstep(0.18, 0.75, blast);
        // A real light curve barely changes during a seconds-long pass. After
        // ignition, hold almost steady and let perspective/edge exit end it.
        float settledBrightness = 1.0;

        vec3 sourceTint = mix(v_Color.rgb, vec3(1.0), 0.10);
        vec3 flashTint = mix(vec3(1.0, 0.995, 0.975), sourceTint, 0.18);
        vec3 ejectaTint = mix(sourceTint, vec3(1.0, 0.64, 0.38), 0.08 + 0.07 * life);
        vec3 hazeTint = mix(sourceTint, vec3(0.72, 0.86, 1.0), 0.12);
        vec3 color = flashTint * (1.12 * flashCore + 0.24 * flashBloom)
            + ejectaTint * (0.38 * waveBody + 0.22 * afterglow)
            + hazeTint * (0.12 * haze + 0.42 * waveFront);
        float alpha = (0.92 * flashCore + 0.20 * flashBloom
            + 0.28 * waveBody + 0.34 * waveFront
            + 0.18 * afterglow + 0.065 * haze)
            * settledBrightness * v_Color.a;
        if (alpha < 0.004) discard;
        gl_FragColor = vec4(color, alpha);
    }
"""

internal const val PULSAR_VERTEX_SHADER = """
    attribute vec2 a_Position;
    attribute vec2 a_Uv;
    attribute vec4 a_Color;
    attribute vec2 a_Params;
    varying vec2 v_Uv;
    varying vec4 v_Color;
    varying vec2 v_Params;
    void main() {
        gl_Position = vec4(a_Position, 0.0, 1.0);
        v_Uv = a_Uv;
        v_Color = a_Color;
        v_Params = a_Params;
    }
"""

internal const val PULSAR_FRAGMENT_SHADER = """
    precision mediump float;
    varying vec2 v_Uv;
    varying vec4 v_Color;
    varying vec2 v_Params;

    void main() {
        vec2 p = (v_Uv - vec2(0.5)) * 2.0;
        float radiusSquared = dot(p, p);
        if (radiusSquared > 1.0) discard;
        float radius = sqrt(radiusSquared);

        float pulse = clamp(v_Params.x, 0.0, 1.0);
        float projection = clamp(v_Params.y, 0.0, 1.0);
        float axial = abs(p.y);
        float across = abs(p.x);

        float core = 1.0 - smoothstep(0.018, 0.13, radius);
        float coreHalo = 1.0 - smoothstep(0.065, 0.25, radius);

        // Perspective shortens poles aimed toward the viewer. Each layer
        // has a continuously feathered cross-section so a close pass stays
        // a narrow light shaft rather than scaling into a flat glowing bar.
        float projected = smoothstep(0.02, 0.92, projection);
        float beamReach = mix(0.20, 0.94, pow(projected, 0.72));
        float along = clamp(axial / max(beamReach, 0.001), 0.0, 1.0);
        float taper = smoothstep(0.04, 0.94, along);
        float widthProjection = mix(0.72, 1.0, projected);
        float rootFade = smoothstep(0.045, 0.13, axial);
        float lengthFade = pow(max(1.0 - along, 0.0), 0.72);

        float shaftHalfWidth = mix(0.048, 0.011, taper) * widthProjection;
        float shaftAcross = clamp(across / max(shaftHalfWidth, 0.002), 0.0, 1.0);
        float shaft = (1.0 - smoothstep(0.0, 1.0, shaftAcross))
            * rootFade * lengthFade;

        float spineHalfWidth = shaftHalfWidth * 0.24 + 0.0025;
        float spineAcross = clamp(across / max(spineHalfWidth, 0.001), 0.0, 1.0);
        float spine = (1.0 - smoothstep(0.0, 1.0, spineAcross))
            * rootFade * pow(max(lengthFade, 0.0), 0.68);

        float sheathHalfWidth = shaftHalfWidth * 2.05 + 0.010;
        float sheathAcross = clamp(across / max(sheathHalfWidth, 0.002), 0.0, 1.0);
        float sheath = (1.0 - smoothstep(0.0, 1.0, sheathAcross))
            * rootFade * lengthFade * lengthFade;

        vec3 beamTint = mix(vec3(0.42, 0.76, 1.0), v_Color.rgb, 0.46);
        vec3 hotTint = vec3(0.965, 0.990, 1.0);
        // Shape energy belongs in alpha. Keeping RGB normalized avoids
        // squaring the soft beam masks under SRC_ALPHA/ONE blending.
        float hotMix = clamp(core * 0.88 + spine * 0.66 + coreHalo * 0.08, 0.0, 1.0);
        vec3 color = mix(beamTint, hotTint, hotMix);
        // The compact core can pulse, but both poles retain full energy.
        float alpha = (core * (0.78 + 0.22 * pulse)
            + coreHalo * (0.07 + 0.04 * pulse)
            + sheath * 0.06
            + shaft * 0.30
            + spine * 0.50) * v_Color.a;
        if (alpha < 0.004) discard;
        gl_FragColor = vec4(color, alpha);
    }
"""

internal const val STELLAR_PHENOMENA_FRAGMENT_SHADER = """
    precision mediump float;
    varying vec2 v_Uv;
    varying vec4 v_Color;
    varying vec2 v_Params;

    void main() {
        vec2 p = (v_Uv - vec2(0.5)) * 2.0;
        float radius = length(p);
        if (radius > 1.0) discard;

        float mode = v_Params.x;
        float shapeOrPhase = clamp(v_Params.y, 0.0, 1.0);
        vec3 color = v_Color.rgb;
        float alpha = 0.0;

        if (mode < 0.5) {
            float showcase = smoothstep(0.10, 0.20, mode);
            // Keep the natural object soft and cheap. The forced morphology is
            // an asymmetric bipolar shell with a dusty waist, not a radial
            // flower or a mechanically repeated pinwheel.
            float flattening = mix(0.66, 0.90, shapeOrPhase);
            float gasRadius = length(vec2(p.x, p.y / flattening));
            float angle = atan(p.y, p.x + 0.00001);
            float knots = 0.74 + 0.16 * sin(angle * 5.0 + shapeOrPhase * 19.0)
                + 0.10 * sin(angle * 9.0 - shapeOrPhase * 7.0);
            float brokenRim = mix(
                0.34,
                1.0,
                smoothstep(0.30, 0.70, 0.5 + 0.5 * sin(angle * 3.0 + shapeOrPhase * 11.0))
            );
            float body = (1.0 - smoothstep(0.18, 0.82, gasRadius)) * knots;
            float rim = (1.0 - smoothstep(0.08, 0.18, abs(gasRadius - 0.66)))
                * knots * brokenRim;
            vec2 lobePoint = vec2(p.x * 1.38, (abs(p.y) - 0.28) * 1.08);
            float lobes = (1.0 - smoothstep(0.18, 0.72, length(lobePoint)))
                * smoothstep(0.08, 0.28, abs(p.y));
            float naturalGas = body * 0.46 + rim * 0.24 + lobes * 0.22;

            vec2 upperPoint = (p - vec2(0.09, 0.27)) / vec2(0.53, 0.70);
            vec2 lowerPoint = (p - vec2(-0.11, -0.23)) / vec2(0.62, 0.64);
            float upperDistance = length(upperPoint);
            float lowerDistance = length(lowerPoint);
            float upperBody = 1.0 - smoothstep(0.18, 1.02, upperDistance);
            float lowerBody = 1.0 - smoothstep(0.16, 1.00, lowerDistance);
            float upperFilament = 1.0 - smoothstep(0.045, 0.17,
                abs(upperDistance - 0.73));
            float lowerFilament = 1.0 - smoothstep(0.050, 0.18,
                abs(lowerDistance - 0.69));

            // Broad offset holes interrupt each lobe independently. Unlike a
            // radial angular gate these cannot reconnect into a closed ring.
            float upperGap = smoothstep(0.13, 0.34,
                length(p - vec2(-0.25, 0.47)));
            float lowerGap = smoothstep(0.12, 0.31,
                length(p - vec2(0.30, -0.36)));
            float upperSegments = smoothstep(0.24, 0.64,
                0.5 + 0.5 * sin(angle * 2.35 + p.x * 2.1 + 1.4));
            float lowerSegments = smoothstep(0.30, 0.68,
                0.5 + 0.5 * sin(angle * 2.85 - p.y * 1.7 - 0.8));
            float cloudTexture = 0.72
                + 0.15 * sin(p.x * 8.7 + p.y * 5.1 + 0.6)
                + 0.10 * sin(p.x * 4.2 - p.y * 10.8 - 1.1);
            float dustyWaist = 1.0 - smoothstep(0.045, 0.16,
                abs(p.y + p.x * 0.12 - 0.01));
            float diffuseBridge = (1.0 - smoothstep(0.10, 0.46,
                length(vec2(p.x / 0.76, p.y / 0.52)))) * 0.18;
            float forcedGas = (
                upperBody * upperGap * 0.43
                + lowerBody * lowerGap * 0.40
            ) * cloudTexture;
            forcedGas += upperFilament * upperSegments * upperGap * 0.38
                + lowerFilament * lowerSegments * lowerGap * 0.34
                + diffuseBridge;
            forcedGas *= 1.0 - dustyWaist * 0.42;
            float gas = mix(naturalGas, forcedGas, showcase);
            float forcedRose = upperFilament * upperSegments * 0.18
                + lowerFilament * lowerSegments * 0.24;
            float roseMix = clamp(
                mix(rim * 0.08, forcedRose, showcase),
                0.0,
                0.28
            );
            color = mix(color, vec3(1.0, 0.34, 0.50), roseMix);
            alpha = gas * v_Color.a * (1.0 - smoothstep(0.76, 1.0, radius));
        } else if (mode < 1.5) {
            float showcase = smoothstep(1.10, 1.22, mode);
            // The normal distant nova remains point-like. A forced showcase has
            // enough angular scale to reveal one broad, incomplete ejecta shell.
            float phase = shapeOrPhase;
            vec2 ejectaPoint = (p - vec2(0.045, -0.025)) * vec2(1.0, 1.08);
            float ejectaDistance = length(ejectaPoint);
            float ejectaRadius = mix(0.18, mix(0.68, 0.76, showcase),
                1.0 - (1.0 - phase) * (1.0 - phase));
            float core = 1.0 - smoothstep(0.025, 0.16, radius);
            float halo = (1.0 - smoothstep(0.06, 0.50, ejectaDistance))
                * (1.0 - phase * 0.72);
            float angle = atan(ejectaPoint.y, ejectaPoint.x + 0.00001);
            float knots = 0.72 + 0.18 * sin(angle * 7.0 + phase * 9.0)
                + 0.10 * sin(angle * 11.0 - phase * 5.0);
            float shellBreaks = mix(
                0.26,
                1.0,
                smoothstep(0.26, 0.68, 0.5 + 0.5 * sin(angle * 3.0 + phase * 7.0))
            );
            float filledEjecta = (1.0 - smoothstep(
                ejectaRadius * 0.48,
                ejectaRadius,
                ejectaDistance
            ))
                * knots;
            float shellWidth = mix(0.13, 0.085, showcase);
            float shell = (1.0 - smoothstep(shellWidth * 0.35, shellWidth,
                abs(ejectaDistance - ejectaRadius))) * knots * shellBreaks;
            float fade = 1.0 - smoothstep(0.62, 1.0, phase);
            color = mix(vec3(0.66, 0.84, 1.0), vec3(0.97, 0.99, 1.0),
                clamp(core * 0.88 + phase * 0.16, 0.0, 1.0));
            alpha = (core * mix(0.70, 0.32, showcase)
                + halo * mix(0.30, 0.38, showcase)
                + filledEjecta * mix(0.14, 0.20, showcase)
                + shell * mix(0.08, 0.52, showcase)) * fade * v_Color.a;
        } else if (mode < 2.5) {
            float showcase = smoothstep(2.10, 2.22, mode);
            // A close-up coronal loop rooted in a warm red dwarf. The natural
            // effect stays compact; the showcase exposes the loop morphology.
            float phase = shapeOrPhase;
            vec2 arcCenter = p - vec2(mix(0.34, 0.30, showcase), 0.0);
            float arcRadius = length(arcCenter);
            float targetRadius = mix(0.33, 0.48, showcase);
            float arc = (1.0 - smoothstep(0.040, mix(0.090, 0.085, showcase),
                abs(arcRadius - targetRadius)));
            float broadArcGate = 1.0 - smoothstep(-0.02, 0.22, -p.x);
            float localizedArcGate = smoothstep(0.12, 0.28, p.x);
            float arcAngle = atan(arcCenter.y, arcCenter.x + 0.00001);
            arc *= mix(broadArcGate, localizedArcGate, showcase)
                * (0.82 + 0.18 * sin(arcAngle * 5.0 + phase * 7.0));
            vec2 footCenterA = mix(vec2(-0.23, 0.28), vec2(0.10, 0.375), showcase);
            vec2 footCenterB = mix(vec2(-0.23, -0.28), vec2(0.10, -0.375), showcase);
            float footA = 1.0 - smoothstep(0.035, 0.115, length(p - footCenterA));
            float footB = 1.0 - smoothstep(0.035, 0.115, length(p - footCenterB));
            float halo = (1.0 - smoothstep(0.08, mix(0.62, 0.50, showcase), radius))
                * mix(0.22, 0.18, showcase);
            float fade = 1.0 - smoothstep(0.18, 1.0, phase);
            color = mix(vec3(1.0, 0.28, 0.14), color, phase * mix(0.22, 0.10, showcase));
            alpha = (arc * mix(0.42, 0.70, showcase)
                + (footA + footB) * 0.26 * showcase + halo) * fade * v_Color.a;
        } else if (mode < 3.0) {
            // Forced eclipsing binaries use real screen-space photospheres.
            // Source-over compositing makes the nearer disk cover the farther
            // disk while surface brightness remains independent of coverage.
            float surfaceBrightness = shapeOrPhase;
            float diskCoverage = 1.0 - smoothstep(0.76, 0.82, radius);
            float halo = (1.0 - smoothstep(0.80, 1.0, radius))
                * (1.0 - diskCoverage) * (0.10 + surfaceBrightness * 0.10);
            float normalizedRadius = min(1.0, radius / 0.80);
            float mu = sqrt(max(0.0, 1.0 - normalizedRadius * normalizedRadius));
            float limb = mix(0.46, 1.0, pow(mu, 0.48));
            float granulation = 0.985 + 0.015 * sin(p.x * 31.0 + p.y * 23.0);
            vec3 photosphere = mix(color * 0.72, color, limb) * granulation;
            photosphere = mix(photosphere, vec3(1.0), limb * 0.16);
            color = photosphere * mix(0.60, 1.04, surfaceBrightness);
            alpha = max(diskCoverage, halo) * v_Color.a;
        } else {
            // Continuous projected accretion disk plus the lensed far side.
            // The opaque event-horizon sprite is composited over this pass.
            float showcase = smoothstep(3.10, 3.22, mode);
            float tilt = clamp(shapeOrPhase, 0.0, 1.0);
            float diskHeight = mix(0.115, 0.245, tilt);
            float diskRadius = length(vec2(p.x / 0.78, p.y / diskHeight));
            float outer = 1.0 - smoothstep(0.82, 1.0, diskRadius);
            float inner = smoothstep(0.34, 0.48, diskRadius);
            float disk = outer * inner;
            float grain = 0.88 + 0.12 * sin(diskRadius * 54.0 + p.x * 17.0);
            disk *= grain;

            float arcCurve = mix(0.48, 0.31, showcase)
                + p.x * p.x * mix(0.16, 0.11, showcase);
            float farArc = 1.0 - smoothstep(
                mix(0.025, 0.018, showcase),
                mix(0.075, 0.052, showcase),
                abs(abs(p.y) - arcCurve));
            farArc *= 1.0 - smoothstep(0.58, 0.78, abs(p.x));
            farArc *= smoothstep(mix(0.42, 0.26, showcase), mix(0.52, 0.32, showcase), abs(p.y));
            farArc *= mix(1.0, mix(0.64, 1.0, step(0.0, p.y)), showcase);

            float doppler = smoothstep(-0.72, 0.64, -p.x);
            float radialHeat = 1.0 - smoothstep(0.40, 0.96, diskRadius);
            vec3 amber = vec3(0.92, 0.48, 0.18);
            vec3 hot = vec3(0.82, 0.94, 1.0);
            vec3 diskColor = mix(amber, hot, clamp(radialHeat * 0.82 + doppler * 0.34, 0.0, 1.0));
            diskColor *= mix(0.62, 1.25, doppler);
            vec3 arcColor = mix(vec3(1.0, 0.70, 0.34), hot, 0.46 + doppler * 0.32);
            float diskAlpha = disk * mix(0.50, 0.78, showcase) * mix(0.62, 1.0, doppler);
            float arcAlpha = farArc * mix(0.22, 0.35, showcase);
            float weight = diskAlpha + arcAlpha;
            color = (diskColor * diskAlpha + arcColor * arcAlpha) / max(0.0001, weight);
            alpha = max(diskAlpha, arcAlpha) * v_Color.a;
        }

        if (alpha < 0.004) discard;
        gl_FragColor = vec4(color, alpha);
    }
"""

internal const val BACKDROP_VERTEX_SHADER = """
    attribute vec2 a_Position;
    varying vec2 v_Uv;
    void main() {
        v_Uv = a_Position * 0.5 + vec2(0.5);
        gl_Position = vec4(a_Position, 0.0, 1.0);
    }
"""

internal const val BACKDROP_FRAGMENT_SHADER = """
    #ifdef GL_FRAGMENT_PRECISION_HIGH
    precision highp float;
    #else
    precision mediump float;
    #endif

    uniform float u_Phase;
    uniform float u_Brightness;
    uniform float u_Aspect;
    uniform float u_Galaxy;
    uniform float u_Density;
    uniform float u_Palette;
    uniform float u_Realism;
    varying vec2 v_Uv;

    float hash(vec2 p) {
        p = fract(p * vec2(123.34, 456.21));
        p += dot(p, p + 45.32);
        return fract(p.x * p.y);
    }

    float cellStar(vec2 uv, float scale, float threshold, float radius) {
        vec2 p = uv * scale;
        vec2 cell = floor(p);
        vec2 f = fract(p) - vec2(0.5);
        float rnd = hash(cell);
        float star = 1.0 - smoothstep(0.0, radius, length(f));
        float gate = smoothstep(threshold, threshold + 0.002, rnd);
        float atmosphericTwinkle = 0.90 + 0.10 * sin(u_Phase * (2.0 + floor(rnd * 7.0)) + rnd * 6.2831);
        float twinkle = mix(atmosphericTwinkle, 1.0, clamp(u_Realism * 1.25, 0.0, 1.0));
        return star * gate * twinkle * (0.35 + hash(cell + 19.7) * 0.65);
    }

    void main() {
        vec2 uv = v_Uv * 2.0 - vec2(1.0);
        uv.x *= u_Aspect;

        float bandAngle = -0.24;
        float c = cos(bandAngle);
        float s = sin(bandAngle);
        vec2 bandUv = vec2(uv.x * c - uv.y * s, uv.x * s + uv.y * c);
        float band = exp(-abs(bandUv.y) * (4.1 - u_Galaxy * 1.4));
        float coreBand = exp(-abs(bandUv.y) * 12.0) * 0.34;
        float cluster = exp(-length((uv - vec2(-0.20, 0.09)) * vec2(0.82, 1.35)) * 1.9);

        vec3 natural = vec3(0.42, 0.52, 0.88);
        vec3 aurora = vec3(0.22, 0.85, 0.76);
        vec3 magenta = vec3(0.88, 0.30, 0.78);
        vec3 deep = vec3(0.30, 0.46, 1.00);
        vec3 bandColor = natural;
        if (u_Palette > 0.5 && u_Palette < 1.5) bandColor = aurora;
        else if (u_Palette > 1.5 && u_Palette < 2.5) bandColor = magenta;
        else if (u_Palette > 2.5) bandColor = deep;

        // The far field is the visual anchor for the approaching stars and galaxies.
        float tiny = cellStar(uv, 72.0, 1.0 - u_Density * 0.054, 0.045);
        float fine = cellStar(uv + vec2(7.1, 3.6), 128.0, 1.0 - u_Density * 0.032, 0.038);
        float dust = cellStar(uv + vec2(2.7, 9.4), 38.0, 1.0 - u_Density * 0.072, 0.050);

        float field = tiny * 0.20 + fine * 0.13 + dust * (0.05 + band * 0.13);
        float nebularGlow = (band * 0.030 + coreBand * 0.036 + cluster * 0.020) * u_Galaxy * 0.66;
        vec3 color = bandColor * nebularGlow + vec3(0.70, 0.78, 1.0) * field;
        float alpha = clamp(nebularGlow + field, 0.0, 0.34);
        gl_FragColor = vec4(color * u_Brightness, alpha);
    }
"""

internal const val LINE_VERTEX_SHADER = """
    attribute vec2 a_Position;
    attribute vec4 a_Color;
    varying vec4 v_Color;
    void main() {
        gl_Position = vec4(a_Position, 0.0, 1.0);
        v_Color = a_Color;
    }
"""

internal const val LINE_FRAGMENT_SHADER = """
    precision mediump float;
    varying vec4 v_Color;
    void main() {
        gl_FragColor = v_Color;
    }
"""

internal const val NEBULA_VERTEX_SHADER = """
    attribute vec2 a_Position;
    attribute vec2 a_Uv;
    attribute vec2 a_NoiseUv;
    attribute vec4 a_Color;
    varying vec2 v_Uv;
    varying vec2 v_NoiseUv;
    varying vec4 v_Color;
    void main() {
        gl_Position = vec4(a_Position, 0.0, 1.0);
        v_Uv = a_Uv;
        v_NoiseUv = a_NoiseUv;
        v_Color = a_Color;
    }
"""

internal const val NEBULA_FRAGMENT_SHADER = """
    #ifdef GL_FRAGMENT_PRECISION_HIGH
    precision highp float;
    #else
    precision mediump float;
    #endif
    uniform sampler2D u_NoiseTexture;
    varying vec2 v_Uv;
    varying vec2 v_NoiseUv;
    varying vec4 v_Color;

    float ovalMask(vec2 uv) {
        vec2 centered = uv - vec2(0.5);
        centered.x *= 0.92;
        centered.y *= 1.10;
        float d = length(centered) * 2.0;
        return 1.0 - smoothstep(0.30, 1.0, d);
    }

    void main() {
        // v_Uv stays in normal 0..1 quad space so the soft oval edge never disappears.
        float mask = ovalMask(v_Uv);
        if (mask <= 0.001) discard;

        // The texture tiles. Integer harmonics preserve continuity when the offset wraps.
        vec4 t1 = texture2D(u_NoiseTexture, v_NoiseUv);
        vec4 t2 = texture2D(u_NoiseTexture, v_NoiseUv * 2.0 + vec2(0.31, 0.47));
        vec4 t3 = texture2D(u_NoiseTexture, v_NoiseUv * 4.0 + vec2(0.61, 0.23));

        float broad = t1.r;
        float detail = t2.g;
        float wisp = t3.b;
        float cloud = clamp(broad * 0.58 + detail * 0.30 + wisp * 0.12, 0.0, 1.0);
        float filaments = smoothstep(0.46, 0.92, detail * 0.65 + wisp * 0.35);

        float density = smoothstep(0.27, 0.72, cloud);
        float alphaShape = mask * (0.06 + density * 0.84 + filaments * 0.30);
        float alpha = alphaShape * v_Color.a;
        if (alpha < 0.001) discard;

        vec3 color = v_Color.rgb * (0.54 + cloud * 0.38 + filaments * 0.16);
        gl_FragColor = vec4(color, alpha);
    }
"""
