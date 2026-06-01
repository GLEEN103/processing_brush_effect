#ifdef GL_ES
precision mediump float;
precision mediump int;
#endif

uniform vec2 uResolution;
uniform vec2 uA;
uniform vec2 uB;
uniform float uWidthA;
uniform float uWidthB;
uniform float uOpacity;
uniform float uDryness;
uniform float uEdgeRoughness;
uniform float uBristleCount;
uniform float uStrokeDistance;
uniform float uSeed;
uniform vec4 uColor;

varying vec4 vertColor;

float hash(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + vec2(45.32));
    return fract(p.x * p.y);
}

float valueNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);

    float a = hash(i);
    float b = hash(i + vec2(1.0, 0.0));
    float c = hash(i + vec2(0.0, 1.0));
    float d = hash(i + vec2(1.0, 1.0));

    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

float fbm(vec2 p) {
    float v = 0.0;
    float amp = 0.5;
    for (int i = 0; i < 4; i++) {
        v += valueNoise(p) * amp;
        p *= 2.03;
        amp *= 0.5;
    }
    return v;
}

void main() {
    vec2 p = vec2(gl_FragCoord.x, uResolution.y - gl_FragCoord.y);
    vec2 ab = uB - uA;
    float len2 = max(dot(ab, ab), 0.0001);
    float rawT = dot(p - uA, ab) / len2;
    float t = clamp(rawT, 0.0, 1.0);
    vec2 center = mix(uA, uB, t);

    vec2 tangent = normalize(ab + vec2(0.0001, 0.0));
    vec2 normal = vec2(-tangent.y, tangent.x);
    vec2 local = p - center;

    float across = dot(local, normal);
    float along = dot(local, tangent);
    float width = mix(uWidthA, uWidthB, t);
    float acrossAbs = abs(across);
    float side = across < 0.0 ? -1.0 : 1.0;

    float edgeNoise = fbm(vec2(t * 9.0 + uSeed * 0.17, side * 3.7 + uSeed * 0.09));
    float edgeScale = mix(0.78, 1.22, edgeNoise * clamp(uEdgeRoughness, 0.0, 1.0));
    float roughWidth = max(1.0, width * edgeScale);
    float roughBody = 1.0 - smoothstep(roughWidth * 0.82, roughWidth, acrossAbs);

    float laneCount = max(4.0, uBristleCount);
    float acrossNorm = clamp(across / max(width, 1.0), -1.25, 1.25);
    float lane = floor((acrossNorm * 0.5 + 0.5) * laneCount);
    float laneRandom = hash(vec2(lane, floor(uSeed)));
    float laneInk = mix(0.28, 1.0, laneRandom);

    float continuousAlong = uStrokeDistance + along;
    float longStreak = fbm(vec2(continuousAlong * 0.032 + uSeed, lane * 0.71));
    float fineStreak = fbm(vec2(continuousAlong * 0.075 + uSeed * 0.43, lane * 1.37 + uSeed));
    float drySignal = longStreak * 0.72 + fineStreak * 0.28 + laneRandom * 0.22;
    float scratch = mix(1.0, smoothstep(uDryness * 0.72, 1.05, drySignal), clamp(uDryness, 0.0, 1.0));

    float centerWeight = 1.0 - smoothstep(0.0, 0.62, abs(acrossNorm));
    scratch = max(scratch, centerWeight * 0.58);

    float tooth = fbm(p * 0.052 + vec2(uSeed, uSeed * 0.37));
    float paperTooth = mix(0.78, 1.05, tooth);

    float alongMask = smoothstep(-0.18, 0.02, rawT) *
            (1.0 - smoothstep(0.98, 1.18, rawT));
    float alpha = roughBody * alongMask * laneInk * scratch * paperTooth * uOpacity;

    if (alpha < 0.003) {
        discard;
    }

    gl_FragColor = vec4(uColor.rgb, alpha * uColor.a) * vertColor;
}
