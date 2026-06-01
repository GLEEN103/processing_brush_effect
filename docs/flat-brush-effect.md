# Flat Brush Dry Smear Effect

이 문서는 참조 이미지처럼 넓고 거칠게 긁힌 검은 붓 자국을 구현하기 위한 설계 문서입니다.
목표 질감은 젖은 원형 붓이 아니라, 물감이 적은 넓은 평붓이 표면을 빠르게 쓸고 지나간 흔적에 가깝습니다.

## Target Look

참조 이미지의 주요 특징은 다음과 같습니다.

- 넓은 직사각형 덩어리: stroke 중심부는 거의 완전히 검고 불투명합니다.
- 찢긴 위아래 edge: 경계가 매끈한 곡선이 아니라 짧은 bristle이 튀어나온 거친 실루엣입니다.
- 수평 scratch: stroke 방향을 따라 흰 줄과 검은 줄이 길게 섞입니다.
- ragged caps: 시작과 끝이 둥글지 않고 bristle 길이가 제각각 끊깁니다.
- dry brush gaps: 잉크가 빈 lane이 생겨 종이색이 길게 드러납니다.

현재 구현의 `brush.frag`는 원형 dab/capsule 기반입니다. 이 방식은 자연스러운 펜 또는 둥근 붓에는 맞지만, 위 이미지처럼 넓은 평붓 smear에는 맞지 않습니다.

## Recommended Architecture

기존 입력 파이프라인은 유지합니다.

```text
mouse input
  -> distance resampling
  -> BrushSegment queue
  -> PGraphics paint layer
  -> fragment shader pass
```

바꿔야 할 부분은 segment의 해석입니다.

```text
current: segment = capsule with radius
target:  segment = flat ribbon with width, bristle lanes, rough edges
```

CPU는 여전히 stroke point, speed, opacity, ink depletion을 계산합니다. GPU shader는 각 segment 주변의 ROI만 처리하면서 flat brush mask와 dry scratch alpha를 계산합니다.

## Concept Map

### BrushSegment

현재 `BrushSegment`는 `radiusA`, `radiusB`, `opacity`, `seed`를 갖습니다. flat brush에서는 다음 의미로 확장합니다.

| Field | Meaning |
|---|---|
| `ax`, `ay`, `bx`, `by` | segment 시작점과 끝점 |
| `widthA`, `widthB` | 평붓의 위아래 폭 |
| `opacity` | 잉크 농도 |
| `dryness` | 흰 scratch와 끊김 강도 |
| `edgeRoughness` | 위아래 edge가 찢기는 정도 |
| `bristleCount` | 폭 방향 lane 개수 |
| `seed` | stroke별 안정적인 랜덤 값 |

기존 `radiusA/radiusB`를 곧바로 `widthA/widthB`처럼 쓸 수 있지만, 이름을 바꾸는 편이 코드 이해에는 좋습니다.

### Shader Coordinates

fragment shader는 각 픽셀을 segment 기준 좌표로 바꿉니다.

```glsl
vec2 p = vec2(gl_FragCoord.x, uResolution.y - gl_FragCoord.y);
vec2 ab = uB - uA;
float len2 = max(dot(ab, ab), 0.0001);
float t = clamp(dot(p - uA, ab) / len2, 0.0, 1.0);
vec2 center = mix(uA, uB, t);

vec2 tangent = normalize(ab + vec2(0.0001, 0.0));
vec2 normal = vec2(-tangent.y, tangent.x);
vec2 local = p - center;

float along = dot(local, tangent);
float across = dot(local, normal);
```

- `t`: segment 진행도입니다. 0은 시작점, 1은 끝점입니다.
- `along`: stroke 방향 좌표입니다. 긴 scratch noise에 씁니다.
- `across`: 붓 폭 방향 좌표입니다. bristle lane과 edge mask에 씁니다.

## Shader Layers

### 1. Flat Body Mask

원형 거리장인 `length(local)`을 쓰지 않습니다. 대신 폭 방향 절댓값으로 평붓 몸통을 만듭니다.

```glsl
float width = mix(uWidthA, uWidthB, t);
float acrossAbs = abs(across);
float body = 1.0 - smoothstep(width * 0.88, width, acrossAbs);
```

이 단계만 있으면 너무 깨끗한 검은 사각형이 됩니다.

### 2. Ragged Edge

위아래 edge를 noise로 흔듭니다. edge noise는 너무 빠르게 바뀌면 지저분한 픽셀 노이즈처럼 보이므로, `t` 방향으로 낮은 주파수를 씁니다.

```glsl
float edgeNoise = fbm(vec2(t * 9.0 + uSeed, sign(across) * 3.7));
float roughWidth = width * mix(0.78, 1.22, edgeNoise * uEdgeRoughness);
float roughBody = 1.0 - smoothstep(roughWidth * 0.82, roughWidth, acrossAbs);
```

### 3. Bristle Lanes

폭 방향을 여러 lane으로 나누면 평붓의 결이 생깁니다.

```glsl
float laneCount = 48.0;
float lane = floor((across / max(width, 1.0) * 0.5 + 0.5) * laneCount);
float laneRandom = hash(vec2(lane, floor(uSeed)));
float laneInk = mix(0.22, 1.0, laneRandom);
```

lane 수가 낮으면 굵은 빗살처럼 보이고, 너무 높으면 그냥 노이즈처럼 보입니다. 기본값은 36-64가 적당합니다.

### 4. Dry Scratch

stroke 방향으로 긴 흰 긁힘을 만듭니다.

```glsl
float streak = fbm(vec2(along * 0.035 + uSeed, lane * 0.71));
float scratch = smoothstep(uDryness, 1.0, streak + laneRandom * 0.35);
```

`uDryness`가 낮으면 먹이 가득한 검은 stroke가 되고, 높으면 흰 줄이 많이 생깁니다.

### 5. Ragged Caps

시작과 끝을 둥글게 만들지 않습니다. lane별로 다른 길이 cutoff를 줍니다.

```glsl
float capJitter = hash(vec2(lane, uSeed + 17.0));
float startCap = smoothstep(-0.05, capJitter * 0.14, t);
float endCap = 1.0 - smoothstep(0.86 + capJitter * 0.14, 1.05, t);
float cap = startCap * endCap;
```

참조 이미지처럼 끝부분이 삐죽삐죽 잘리려면 cap jitter가 필요합니다.

### 6. Final Alpha

각 레이어를 곱해서 최종 alpha를 만듭니다.

```glsl
float alpha = roughBody * laneInk * scratch * cap * uOpacity;

if (alpha < 0.003) {
    discard;
}

gl_FragColor = vec4(uColor.rgb, alpha * uColor.a);
```

## CPU Changes

### Brush State

현재 `currentRadius()`는 둥근 dab 반지름을 계산합니다. flat brush에서는 다음처럼 분리합니다.

```java
private float currentWidth() {
    float inkTaper = lerp(0.55f, 1.0f, stroke.ink);
    float speedSpread = constrain(1.05f - stroke.speed / 3200.0f, 0.78f, 1.0f);
    return lerp(24.0f, 58.0f, stroke.pressure) * inkTaper * speedSpread;
}

private float currentDryness() {
    float speedDry = constrain(stroke.speed / 1800.0f, 0.0f, 1.0f);
    float inkDry = 1.0f - stroke.ink;
    return constrain(0.34f + speedDry * 0.28f + inkDry * 0.38f, 0.0f, 1.0f);
}
```

- 느리게 움직이면 넓고 진합니다.
- 빠르게 움직이면 긁힘이 늘고 opacity가 낮아집니다.
- stroke가 길어질수록 ink가 줄어 dry gap이 늘어납니다.

### CPU Fallback

shader가 실패해도 사용자가 결과를 볼 수 있게 CPU base pass를 유지합니다. 다만 현재 fallback은 round line입니다. 목표 이미지에는 다음이 더 맞습니다.

```java
private void drawBaseFlatSegment(BrushSegment segment) {
    float dx = segment.bx - segment.ax;
    float dy = segment.by - segment.ay;
    float len = max(0.001f, sqrt(dx * dx + dy * dy));
    float nx = -dy / len;
    float ny = dx / len;
    float w0 = segment.widthA;
    float w1 = segment.widthB;

    paintLayer.resetShader();
    paintLayer.noStroke();
    paintLayer.fill(14, 12, 10, constrain(segment.opacity * 150.0f, 24.0f, 110.0f));
    paintLayer.quad(
            segment.ax + nx * w0, segment.ay + ny * w0,
            segment.bx + nx * w1, segment.by + ny * w1,
            segment.bx - nx * w1, segment.by - ny * w1,
            segment.ax - nx * w0, segment.ay - ny * w0
    );
}
```

이 fallback은 검은 ribbon을 보장하고, shader가 그 위에서 edge와 scratch를 깎아내는 역할을 합니다.

## Implementation Plan

### Phase 1: Make the Shape Flat

1. `BrushSegment`의 `radiusA/radiusB`를 `widthA/widthB`로 바꿉니다.
2. CPU fallback을 round `line()`에서 `quad()`로 바꿉니다.
3. `brush.frag`의 capsule 거리장 `length(local)`을 `abs(across)` 기반 flat mask로 바꿉니다.

완료 기준: 드래그하면 둥근 선이 아니라 넓은 검은 ribbon이 남습니다.

### Phase 2: Add Bristle Lanes

1. shader에 lane 계산을 추가합니다.
2. lane별 alpha random을 적용합니다.
3. lane 수를 uniform `uBristleCount`로 받습니다.

완료 기준: stroke 안에 폭 방향으로 미세한 줄무늬가 보입니다.

### Phase 3: Add Dry Scratch

1. `along` 방향 noise를 추가합니다.
2. `uDryness`를 CPU에서 속도와 ink로 계산합니다.
3. scratch가 너무 강하면 중심부가 비어 보이므로 중심부 alpha 하한을 둡니다.

완료 기준: 참조 이미지처럼 수평으로 긴 흰 긁힘이 생깁니다.

### Phase 4: Add Ragged Edge and Caps

1. edge roughness noise로 위아래 경계를 흔듭니다.
2. 시작/끝 cap을 lane별 cutoff로 바꿉니다.
3. 빠른 stroke에서 끝부분 bristle 길이를 더 불규칙하게 만듭니다.

완료 기준: stroke 양끝과 위아래가 가위로 자른 듯하지 않고 붓털처럼 찢겨 보입니다.

## Parameter Reference

| Parameter | Default | Range | Effect |
|---|---:|---:|---|
| `uWidthA`, `uWidthB` | 36 | 8-96 | 평붓 폭 |
| `uOpacity` | 0.55 | 0-1 | 잉크 진하기 |
| `uDryness` | 0.45 | 0-1 | 흰 scratch 양 |
| `uEdgeRoughness` | 0.75 | 0-1 | 위아래 edge 찢김 |
| `uBristleCount` | 48 | 12-96 | bristle lane 수 |
| `uSeed` | stroke random | any | stroke별 고정 랜덤 |

## Troubleshooting

### Severe breaks between segments

Observed symptom: a curved stroke appears as many separated rectangular stamps, with visible gaps, fan-shaped seams, or repeated dark blocks.

This is not primarily a shader noise problem. It is a stroke reconstruction problem. The current renderer treats every resampled segment as a separate flat brush stamp:

```text
segment 1: t = 0..1, apply start cap and end cap
segment 2: t = 0..1, apply start cap and end cap
segment 3: t = 0..1, apply start cap and end cap
```

That means the shader cuts the beginning and end of every tiny segment. On a long stroke, those repeated caps become gaps. When the mouse turns, each quad also uses only its own tangent, so adjacent flat ribbons do not share a proper join. The result is a stack of disconnected flat stamps rather than one continuous brush stroke.

#### Root causes

| Cause | Where it appears | Effect |
|---|---|---|
| Per-segment cap masking | `brush.frag` computes `startCap` and `endCap` from local `t` for every segment | Every segment is faded/cut at both ends |
| No stroke-level progress | `BrushSegment` has no `strokeStartT` / `strokeEndT` or segment index | Shader cannot know which segment is the real stroke start or end |
| No overlap extension | CPU draws exact `ax -> bx` segments | Small gaps appear when spacing, alpha, or edge roughness trims endpoints |
| No miter/bevel join | CPU fallback uses one quad per segment | Turns create wedge gaps or dark fan overlaps |
| Lane random keyed by local segment | `laneRandom = hash(vec2(lane, floor(uSeed)))` plus local caps | Bristle pattern does not flow through the stroke |
| Dryness too strong per segment | `uDryness` can erase already-short segments | Short segments become almost invisible |

#### Immediate fixes

1. Only apply ragged caps at the true stroke start and true stroke end.

   Add two fields to `BrushSegment`:

   ```java
   final float strokeStart;
   final float strokeEnd;
   ```

   These should be normalized over the full stroke, not each segment. Then pass them to the shader:

   ```java
   brushShader.set("uStrokeStart", segment.strokeStart);
   brushShader.set("uStrokeEnd", segment.strokeEnd);
   ```

   In the shader, use local caps only when the segment is near the real start/end:

   ```glsl
   float startGate = smoothstep(0.0, 0.04, uStrokeStart);
   float endGate = 1.0 - smoothstep(0.96, 1.0, uStrokeEnd);

   float startCap = mix(
       smoothstep(-0.06, capJitter * 0.16, t),
       1.0,
       startGate
   );

   float endCap = mix(
       1.0 - smoothstep(0.84 + capJitter * 0.15, 1.06, t),
       1.0,
       endGate
   );
   ```

   Practical shortcut: if full stroke progress is not available yet, disable `startCap/endCap` for all drag-generated segments and keep it only for click dabs.

2. Extend each segment slightly along its tangent.

   Before creating the draw quad, expand `uA/uB` by 20-40% of spacing:

   ```java
   float dx = segment.bx - segment.ax;
   float dy = segment.by - segment.ay;
   float len = max(0.001f, sqrt(dx * dx + dy * dy));
   float tx = dx / len;
   float ty = dy / len;
   float overlap = max(2.0f, max(segment.widthA, segment.widthB) * 0.10f);

   shaderA = vec2(segment.ax - tx * overlap, segment.ay - ty * overlap);
   shaderB = vec2(segment.bx + tx * overlap, segment.by + ty * overlap);
   ```

   This prevents endpoint alpha falloff from creating visible seams.

3. Reduce resampling spacing for flat brush.

   The current `currentWidth() * 0.18` can still be too sparse during fast turns. Use curvature-aware spacing:

   ```java
   float baseSpacing = max(1.0f, currentWidth() * 0.08f);
   float turnFactor = mapTurnAngleToFactor(previousDirection, currentDirection); // 0.35..1.0
   float spacing = baseSpacing * turnFactor;
   ```

   Straight strokes can use wider spacing. Curves need denser segments.

4. Use a continuous lane coordinate.

   Lane identity should come from width direction, but the scratch phase should use cumulative stroke distance:

   ```glsl
   float streak = fbm(vec2((uStrokeDistance + along) * 0.032 + uSeed, lane * 0.71));
   ```

   This keeps the bristle streak flowing across segment boundaries.

#### Better medium-term fix: render stroke ribbons, not isolated stamps

The robust fix is to build a polyline ribbon on the CPU:

```text
samples -> smoothed centerline -> left/right edge vertices -> joined triangle strip -> shader
```

For each sample:

1. Compute the tangent from neighboring samples, not only the current segment.
2. Compute the normal.
3. Emit left and right edge vertices.
4. Use bevel or miter joins at turns.
5. Store stroke progress and lane coordinates as attributes or uniforms.

This turns the stroke into one continuous mesh. The shader then shades the mesh, instead of each segment pretending to be a standalone stroke.

Processing's basic `PShader` path makes custom vertex attributes awkward, so the practical compromise is:

- Short term: overlapped segment quads with caps disabled except at stroke ends.
- Medium term: CPU-generated `PShape` triangle strip with texture coordinates.
- Long term: GPU instancing or parameter texture for many simultaneous strokes.

#### Recommended patch order

1. Remove per-segment `startCap/endCap` from `brush.frag`.
2. Add tangent overlap to `uA/uB`.
3. Reduce spacing from `width * 0.18` to `width * 0.08`.
4. Add stroke cumulative distance to `BrushSegment` and use it for streak phase.
5. Add real start/end caps only after stroke-level progress exists.

After steps 1-3, the visible gaps should mostly disappear. Steps 4-5 improve continuity and restore ragged stroke ends without reintroducing repeated cuts.

Current implementation status:

- Applied: per-segment caps removed from `brush.frag`.
- Applied: segment endpoints are expanded along the tangent before CPU fallback and shader drawing.
- Applied: spacing is reduced to `currentWidth() * 0.08`.
- Applied: `BrushSegment.strokeDistance` drives continuous scratch noise.
- Deferred: true stroke-level start/end caps. Reintroduce only after the renderer tracks whole-stroke progress.

### Stroke starts too dark or blocky

Observed symptom: the beginning of a stroke creates a dense black block, even when the rest of the stroke looks acceptable.

This comes from over-accumulation at stroke start:

- The initial mouse press can enqueue a dab before the brush has movement direction.
- Initial `pressure` and `ink` are high, so width and opacity are high immediately.
- Dense spacing plus segment overlap causes several early quads to cover nearly the same pixels.
- Dry scratch is low at the beginning if it only follows speed and ink depletion, so the first marks are solid.

The fix is to use a stroke-start ramp. Width and opacity should fade in over a short distance, while dryness starts higher and settles down.

Recommended CPU model:

```java
private static final float START_RAMP_DISTANCE = 180.0f;

private float strokeStartRamp() {
    float t = constrain(stroke.distance / START_RAMP_DISTANCE, 0.0f, 1.0f);
    return t * t * (3.0f - 2.0f * t);
}
```

Apply it to width and opacity:

```java
float startRamp = strokeStartRamp();
float width = lerp(minWidth * 0.48f, targetWidth, startRamp);
float opacity = baseOpacity * lerp(0.08f, 1.0f, startRamp);
```

Apply the inverse to dryness:

```java
float dryness = baseDryness + (1.0f - startRamp) * 0.22f;
```

Also avoid drawing a full initial click dab for drag strokes. If click-only marks are needed, handle them as a separate tool behavior or use a very low-opacity dab that does not overlap the first drag segment.

Current implementation status:

- Applied: `mousePressed()` initializes stroke state but no longer enqueues a full initial dab.
- Applied: `START_RAMP_DISTANCE` controls width and opacity fade-in.
- Applied: early stroke dryness is boosted to prevent solid black start blocks.

### Vertical or horizontal rectangular artifacts

Observed symptom: a diagonal stroke produces sudden vertical or horizontal rectangular protrusions near segment ends, even though the mouse path itself is smooth.

This is a shader clipping artifact, not a mouse sampling artifact. After removing per-segment caps to reduce gaps, the shader still clamps `t` before computing the segment center:

```glsl
float t = clamp(dot(p - uA, ab) / len2, 0.0, 1.0);
vec2 center = mix(uA, uB, t);
```

Pixels past `uA` or `uB` collapse onto the nearest endpoint. If those pixels are within the brush width, `roughBody` can remain non-zero. Because the CPU draws an axis-aligned ROI rectangle around each segment, the over-extended strip becomes visible as a vertical or horizontal cut at the ROI boundary.

The fix is to keep two progress values:

- `rawT`: unclamped progress used only to reject fragments too far before or after the segment.
- `t`: clamped progress used for normal segment shading, width interpolation, edge noise, and centerline projection.

Recommended shader pattern:

```glsl
float rawT = dot(p - uA, ab) / len2;
float t = clamp(rawT, 0.0, 1.0);

float alongMask = smoothstep(-0.18, 0.02, rawT) *
        (1.0 - smoothstep(0.98, 1.18, rawT));

float alpha = roughBody * alongMask * laneInk * scratch * paperTooth * uOpacity;
```

This is intentionally not the old ragged cap. The mask allows soft overhang beyond both endpoints so overlapped segments can still blend, but it prevents the brush body from extending all the way to the ROI rectangle edge.

Current implementation status:

- Applied: `brush.frag` now computes `rawT` before clamping.
- Applied: final alpha includes a soft `alongMask` with endpoint tolerance.

### Nothing is drawn

- `pixelDensity(1)`이 `settings()`에 있는지 확인합니다.
- `uResolution`과 mouse coordinates가 같은 좌표계를 쓰는지 확인합니다.
- shader uniform은 `paintLayer.shader(brushShader)` 호출 전에 설정해야 합니다.
- CPU fallback이 먼저 보이게 만든 뒤 shader를 얹습니다.

### Stroke is too round

- `strokeCap(ROUND)` fallback을 쓰고 있는지 확인합니다.
- shader에서 `length(local)`을 쓰고 있다면 flat brush가 아닙니다.
- `abs(across)` 기반 mask로 교체합니다.

### Stroke is noisy but not brush-like

- random을 픽셀마다 독립적으로 쓰고 있을 가능성이 높습니다.
- 폭 방향 lane과 진행 방향 streak를 분리합니다.
- edge noise는 낮은 주파수, scratch noise는 긴 방향성을 갖게 만듭니다.

### Center is too empty

- `uDryness`를 낮춥니다.
- `laneInk`의 최솟값을 올립니다.
- 중심부에는 alpha floor를 둡니다.

## Related Files

- `src/main/java/org/processing/Main.java`: input sampling, stroke state, segment queue, CPU fallback
- `src/main/resources/shaders/brush.frag`: current shader pass, to be replaced with flat brush logic
- `src/main/resources/shaders/brush.vert`: Processing color vertex shader
- `deep-research-report.md`: broader research background for dab engines, shader passes, and GPU ROI rendering
