# 얇은 fringe 역방향 진행 원인 조사 및 순차 해결 계획

## 목적

이 문서는 붓 선 바깥에 생기는 얇은 fringe 선이 진행 방향과 반대로 움직이거나
반대로 사라지는 것처럼 보이는 현상을 체계적으로 조사하기 위한 계획이다.

핵심 목표는 바로 큰 구조 변경으로 넘어가지 않고, 가능한 원인을 작은 단위로
분리해 검증하고, 낮은 위험도 순서대로 해결책을 적용하는 것이다.

## 현재 관찰

첨부 이미지에서 보이는 현상은 하나가 아니라 여러 계층으로 보인다.

1. 시작부 또는 급격히 꺾이는 구간 안쪽에 짧은 독립 얇은 선이 남는다.
2. 긴 stroke 끝단 근처에서 여러 개의 얇은 선이 body와 다른 방향으로 뻗는다.
3. 일부 얇은 선은 연속적인 붓털이라기보다 점선 또는 파편처럼 남는다.
4. 얇은 선이 사라질 때 “오래된 쪽부터 마름”이 아니라 “반대 방향으로 먹힘”처럼
   보인다.

따라서 원인을 하나로 가정하면 위험하다. 적어도 다음 세 문제를 분리해야 한다.

```text
생성 위치 문제: fringe가 body와 너무 떨어진 별도 경로에 생김
생성 순서 문제: field가 trail의 birth order를 모르고 capsule shape만 침식함
끝점 처리 문제: stroke 시작/끝 spline 보정이 비정상적인 tangent를 만듦
```

## 현재 구현 요약

관련 흐름은 `Main.java` 기준으로 다음이다.

```text
rawSamples
  -> Catmull-Rom span
  -> centerline sample segment
  -> bodyField: 중심선 capsule envelope deposit
  -> fringeField: bristle offset capsule deposit
  -> erosion threshold로 body/fringe 합성 렌더
```

중요한 현재 상태:

- `StrokeState`는 시작점 샘플을 두 번 넣어 spline 시작 조건을 만든다.
- `mouseReleased()`는 마지막 샘플을 두 번 추가해 남은 spline span을 flush한다.
- fringe 위치는 중심선 tangent/normal과 `bristle.restOffsetX/Y`에서 계산된다.
- fringe 전용으로 `restOffsetY`를 축소하고, 앞쪽 offset은 더 강하게 줄인다.
- 첫 fringe segment는 seed-only 처리하고, `FRINGE_START_DISTANCE` 동안 persistence를
  ramp-in 한다.
- `fringeField`는 cell의 생성 순서나 bristle id를 저장하지 않고, max-depth field로만
  합성된다.

## 가설 목록

### 가설 A: longitudinal offset이 회전하는 tangent와 만나 별도 곡선을 만든다

가장 가능성이 높은 구조적 원인이다.

fringe 위치는 다음 형태다.

```text
fringe = center + normal * restOffsetX + tangent * scaledRestOffsetY
```

직선에서는 큰 문제가 없지만, 곡선에서는 tangent가 계속 회전한다. 같은 bristle의
앞뒤 offset 위치를 이어 그리면 중심선과 다른 별도 곡선이 생긴다. 이 별도 곡선이
body 밖에 오래 남으면 역방향으로 긁힌 얇은 선처럼 보인다.

시각적 특징:

- 곡률이 큰 곳에서 잘 보인다.
- body와 일정 거리를 두고 평행하거나 교차하는 얇은 선이 남는다.
- segment 방향 자체는 forward여도 시각적으로는 역방향처럼 보인다.

검증:

- `FRINGE_FORWARD_OFFSET_SCALE`과 `FRINGE_BACK_OFFSET_SCALE`을 0으로 두면 현상이
  크게 줄어드는지 본다.
- `restOffsetX`만 사용해 fringe를 만들었을 때 곡선 안쪽 독립 선이 사라지는지 본다.

해결:

1. fringe deposit에서는 longitudinal offset을 더 줄인다.
2. 앞쪽 offset뿐 아니라 뒤쪽 offset도 곡률 구간에서는 줄인다.
3. 최종적으로는 simulation bristle 위치와 render fringe 위치를 분리한다.

### 가설 B: 시작점 중복 샘플이 첫 spline tangent를 불안정하게 만든다

이미 일부 대응한 초기화 문제다.

시작 시 raw sample은 다음처럼 구성된다.

```text
p0 = start
p1 = start
p2 = first movement
p3 = second movement
```

첫 tangent는 실제 손 움직임이 충분히 누적되기 전에 결정된다. 이 시점에 bristle
trail 이전 위치도 없으므로, 첫 fringe가 body 바깥에 갑자기 생길 수 있다.

시각적 특징:

- stroke 시작부 근처에 짧은 독립 선이 남는다.
- 같은 stroke의 중반 이후에는 반복되지 않는다.

현재 대응:

- 첫 fringe segment는 deposit하지 않고 trail 위치만 seed한다.
- `FRINGE_START_DISTANCE = 32px` 동안 fringe persistence를 ramp-in 한다.

추가 해결:

1. 시작부에서 fringe deposit 자체를 더 늦춘다.
2. 시작부 Catmull-Rom 대신 첫 두 점은 선형 보간으로 처리한다.
3. 시작부 tangent 안정화 전까지 bristle offset을 normal 방향으로만 제한한다.

### 가설 C: release flush가 끝단 tangent를 접으며 빗살형 fringe를 만든다

첨부 이미지 오른쪽 끝단의 여러 얇은 선은 시작부보다 끝단 처리와 더 잘 맞는다.

release 시 마지막 샘플을 두 번 추가한다.

```text
..., p(n-2), p(n-1), p(n), p(n), p(n)
```

이 방식은 Catmull-Rom 끝점을 닫기 위한 흔한 처리지만, 마지막 실제 이동 방향과
중복점이 만나면서 tangent가 급격히 줄거나 접힐 수 있다. bristle offset 경로는 이
작은 tangent 변화도 증폭해서, 끝단에 얇은 선 여러 개가 역방향으로 몰린 것처럼
보일 수 있다.

시각적 특징:

- stroke가 끝난 직후 끝단 근처에서 잘 보인다.
- 여러 fringe가 body 끝보다 살짝 앞뒤로 갈라져 보인다.
- cursor가 멈추거나 release할 때 갑자기 드러난다.

검증:

- `flushBristleSpline()`에서 마지막 샘플 중복을 한 개만 넣거나, 마지막 tangent
  방향으로 extrapolated point를 넣어 비교한다.
- release 직전까지는 괜찮다가 release 후에만 생기는지 영상으로 확인한다.

해결:

1. 마지막 중복 샘플 대신 마지막 이동 벡터를 이용한 extrapolated control point를 쓴다.
2. release flush 구간에서는 fringe deposit을 하지 않고 body만 마감한다.
3. 끝단 N px에서는 fringe를 별도 tip primitive로 관리한다.

### 가설 D: fringeField가 생성 순서를 저장하지 않아 소멸 방향이 뒤집혀 보인다

현재 field는 다음 값만 저장한다.

```text
field = max(field, currentErosion + signedCoverage + persistenceDepth)
```

여기에는 “이 cell이 언제 생성됐는가”나 “trail의 앞/뒤가 어디인가”가 없다. 따라서
erosion이 진행되면 먼저 생성된 부분부터 사라지는 것이 아니라, capsule의 얕은
가장자리와 cap부터 사라진다.

시각적 특징:

- 얇은 선의 양끝이 동시에 닳는다.
- segment cap이 점이나 파편처럼 남는다.
- 사용자는 이를 역방향 소멸로 인식할 수 있다.

검증:

- fringe erosion을 매우 느리게 하면 역방향 “진행”이 줄고 단순 잔상으로 보이는지 본다.
- 반대로 fringe erosion을 빠르게 하면 cap 파편이 더 두드러지는지 본다.

해결:

1. segment-local directional persistence는 사용하지 않는다. 점무늬가 생긴다.
2. bristle별 누적 travel 또는 stroke distance 기반 depth를 넣는다.
3. 근본적으로는 hairline trail primitive를 따로 유지해 point 순서대로 제거한다.

### 가설 E: persistence boost가 얇은 선을 너무 오래 살린다

얇은 bristle은 radius가 작아서 빨리 사라져야 자연스럽지만, 현재는 얇을수록
`fringePersistenceDepth()`가 더 큰 값을 준다. 이 보정은 얇은 선을 보이게 만드는 데
필요하지만, body와 분리된 잘못된 fringe도 오래 살린다.

시각적 특징:

- 매우 얇은 선만 유독 오래 남는다.
- 굵은 body가 안정적인데도 바깥 hairline만 지저분하게 보인다.

검증:

- `FRINGE_MAX_PERSISTENCE_DEPTH`를 낮추면 역방향 잔상이 줄어드는지 본다.
- `FRINGE_MIN_VISIBLE_RADIUS`를 낮추거나 높여 얇은 선 지속 시간이 어떻게 변하는지 본다.

해결:

1. persistence boost를 위치 조건과 결합한다. body 경계에서 멀수록 boost를 줄인다.
2. 시작/끝 flush 구간에서는 persistence boost를 낮춘다.
3. 얇은 선은 오래 살리되, 일정 거리 이상 body와 분리되면 빠르게 지운다.

### 가설 F: hard forward filter가 끊김과 점무늬를 만든다

`isForwardFringeSegment()`는 segment 벡터가 stroke tangent와 너무 반대면 deposit을
막는다. 이 필터는 극단적 역방향 segment를 줄일 수 있지만, 중간 segment를 통째로
누락시켜 선을 파편화할 수도 있다.

시각적 특징:

- 얇은 선이 연속되지 않고 dash처럼 보인다.
- curve 구간에서 일부 bristle만 끊겨 보인다.

검증:

- filter를 완전히 끄고 긴 연속 역방향 선이 늘어나는지 본다.
- threshold를 더 낮춰 hard skip 빈도를 줄였을 때 점무늬가 줄어드는지 본다.

해결:

1. hard skip 대신 opacity/persistence 감쇠로 바꾼다.
2. dot 값이 낮은 segment는 deposit을 끊지 말고 radius나 depth만 줄인다.
3. 극단적인 경우만 skip한다.

### 가설 G: fringe 허용 영역이 너무 넓다

현재 fringe는 외곽 ring 조건만 만족하면 stroke 중간에서도 남을 수 있다. 하지만
시각적으로 자연스러운 붓털 갈라짐은 주로 시작부, 끝단, body 경계 근처, 마른 구간에
제한되어야 한다.

시각적 특징:

- stroke 중간부에도 긴 얇은 hairline이 남는다.
- body 안쪽 또는 바깥쪽에 독립 선이 계속 따라온다.

검증:

- 최신 tip 구간 또는 stroke 끝단에서만 fringe를 허용하면 문제가 줄어드는지 본다.
- body 경계에서 일정 거리 이상 떨어진 fringe를 제거하면 역방향 선이 줄어드는지 본다.

해결:

1. fringe deposit에 edge band mask를 추가한다.
2. stroke 중간부의 독립 fringe는 texture로 대체하고, geometry fringe는 tip/edge로 제한한다.
3. 장기적으로 tipMask와 edgeMask를 별도 field로 둔다.

### 가설 H: half-resolution field와 edge AA가 hairline 방향성을 왜곡한다

현재 field는 `INK_FIELD_SCALE = 0.5`이다. 얇은 fringe는 field 픽셀 몇 개로만 표현된다.
이때 capsule의 작은 방향 차이와 upscaling이 결합하면 얇은 점선이나 비스듬한 잔상이
강조될 수 있다.

시각적 특징:

- 얇은 선이 계단형 또는 dotted line처럼 보인다.
- 확대하면 실제 경로보다 픽셀 grid 영향이 커 보인다.

검증:

- `INK_FIELD_SCALE = 1.0`으로 비교한다.
- edge AA width를 조정해 hairline 파편이 줄어드는지 본다.

해결:

1. full-res field 실험으로 원인 여부를 확인한다.
2. thin fringe만 full-res 또는 별도 hairline buffer에 렌더한다.
3. field upscaling에 보간/AA 전략을 분리한다.

## 순차 적용 계획

아래 순서는 “가장 작은 변경으로 원인을 좁히는 순서”다. 각 단계는 독립적으로
적용하고 스크린샷을 남겨 비교한다.

### 0단계: 재현 기준 고정

- 같은 속도, 같은 곡률, 같은 방향의 stroke 3개를 기준 케이스로 정한다.
- 시작부 아티팩트와 끝단 아티팩트를 별도 케이스로 저장한다.
- 가능하면 body와 fringe를 다른 색으로 잠깐 렌더하는 debug mode를 둔다.

판단:

- 현상이 fringe layer에서만 생기면 fringe 원인으로 확정한다.
- body에서도 같은 방향 문제가 보이면 spline/body envelope도 조사한다.

### 1단계: 끝단 release 원인 확인

가장 먼저 확인해야 한다. 새 이미지의 오른쪽 끝단 현상은 release flush 가능성이 높다.

실험:

1. release 전후 스크린샷을 비교한다.
2. `flushBristleSpline()`에서 fringe deposit을 임시로 막는다.
3. 마지막 중복 샘플 대신 extrapolated end point를 쓰는 실험을 한다.

성공 기준:

- release 순간 생기는 빗살형 얇은 선이 줄어든다.

다음 구현 후보:

```text
release flush span에서는 body만 deposit
또는 duplicated end point 대신 last tangent extrapolation 사용
```

### 2단계: longitudinal offset 원인 축소

실험:

1. fringe longitudinal offset을 0으로 둔다.
2. forward/back scale을 더 낮춘다.
3. 곡률이 큰 구간에서만 longitudinal offset을 자동 감쇠한다.

성공 기준:

- 곡선 안쪽/바깥쪽 독립 hairline이 줄어든다.
- fringe가 body 경계 근처에 더 안정적으로 붙는다.

다음 구현 후보:

```text
curvatureT = angleBetween(previousTangent, currentTangent)
longitudinalScale *= 1.0 - curvatureT
```

### 3단계: hard forward filter를 soft attenuation으로 변경

실험:

1. `isForwardFringeSegment()` skip을 제거한다.
2. dot 값이 낮을수록 persistence만 낮춘다.

성공 기준:

- 점선/파편화가 줄어든다.
- 극단적인 역방향 hairline은 크게 늘지 않는다.

다음 구현 후보:

```text
forwardT = smoothstep(-0.35, 0.25, forwardDot)
persistenceDepth *= forwardT
radius *= lerp(0.6, 1.0, forwardT)
```

### 4단계: fringe persistence를 위치 조건과 결합

실험:

1. `FRINGE_MAX_PERSISTENCE_DEPTH`를 낮춘다.
2. body 경계에서 멀리 떨어진 fringe의 persistence를 낮춘다.
3. 시작부와 release flush 구간에서는 persistence boost를 별도로 낮춘다.

성공 기준:

- 잘못 생성된 얇은 선이 오래 버티지 않는다.
- 정상적인 edge bristle 질감은 유지된다.

다음 구현 후보:

```text
distanceFromBodyEdgeT = ...
persistenceDepth *= edgeBandT
```

### 5단계: 생성 순서가 있는 thin fringe 모델 도입

위 단계로도 “소멸 방향”이 해결되지 않으면 field 하나로는 한계가 있다는 뜻이다.

실험:

1. 얇은 fringe만 짧은 trail primitive 목록으로 유지한다.
2. 오래된 point부터 제거한다.
3. 남은 polyline만 field 또는 직접 렌더에 올린다.

성공 기준:

- 얇은 선이 사용자가 기대하는 방향으로 마른다.
- capsule cap이 점처럼 남는 문제가 줄어든다.

비용:

- 데이터 구조가 늘어난다.
- dirty bounds 또는 재deposit 전략이 필요하다.

## 추천 우선순위

현재 이미지 기준의 추천 순서는 다음이다.

1. **release flush fringe 차단 또는 end tangent extrapolation**
   - 오른쪽 끝단 빗살형 현상과 가장 직접적으로 맞다.
2. **곡률 기반 longitudinal offset 감쇠**
   - 곡선부 독립 hairline을 줄이는 핵심 조치다.
3. **hard forward filter를 soft attenuation으로 변경**
   - 점선/파편화를 줄이는 안정화 조치다.
4. **persistence boost를 edge/tip 조건과 결합**
   - 잘못 생긴 얇은 선이 오래 남는 문제를 줄인다.
5. **thin fringe 전용 trail primitive**
   - field 모델의 한계를 넘는 장기 해결책이다.

## 보류해야 할 접근

다음 접근은 당장 피하는 것이 좋다.

- segment-local directional persistence 재도입
  - 각 segment 앞쪽 cap만 살아남아 점무늬를 만들 가능성이 크다.
- forward dot hard skip 강화
  - 실제 원인인 offset 경로 분리를 해결하지 못하고 끊김만 늘릴 수 있다.
- fringe radius를 단순히 줄이기
  - 선이 덜 보일 뿐, 역방향 생성과 소멸 순서 문제는 남는다.
- body field까지 방향성 erosion을 넣기
  - 닫힌 면이 안정적으로 줄어드는 현재 장점을 깨뜨릴 수 있다.

## 다음 문서화/구현 체크리스트

각 해결 단계를 적용할 때 다음을 기록한다.

- 적용한 가설 번호
- 변경한 파라미터 또는 함수
- 시작부, 곡선부, 끝단 각각의 before/after 스크린샷
- body 연결성이 깨졌는지 여부
- fringe 질감이 너무 사라졌는지 여부
- 다음 단계로 넘어갈지, 이전 변경을 유지할지 결정

이 방식으로 진행하면 “역방향처럼 보인다”는 큰 증상을 생성 위치, 생성 순서, 끝점
처리, persistence 튜닝 문제로 나누어 다룰 수 있다.
