# 붓털 건조 시뮬레이션 영역별 정리

이 문서는 `bristle-drying-simulation-plan.md`에 누적된 실험과 의사결정을
영역별로 다시 정리한 한국어 요약본이다. 원본 문서는 시간순 히스토리로 두고,
이 문서는 앞으로의 구현 방향을 빠르게 판단하기 위한 기준 문서로 사용한다.

## 1. 최종 목표

최종 목표는 붓털을 단순히 여러 개의 선으로 그리는 것이 아니다.

원하는 결과:

- 한 번 그은 붓 선은 하나의 닫힌 면으로 간주된다.
- 시간이 지나면 그 닫힌 면의 면적이 점차 줄어든다.
- 줄어드는 동안 alpha fade가 아니라, 실제로 보이는 검은 영역이 감소해야 한다.
- 붓털 느낌은 선을 여러 갈래로 찢는 방식이 아니라, 폭 변화, 경계 거칠기,
  내부 질감으로 표현한다.
- 대량의 붓털이나 긴 선에서도 계산량이 폭발하지 않아야 한다.

현재 결론:

```text
붓털이 직접 최종 geometry를 만든다
  -> 내부 균열, lane 분리, 세그먼트 단절이 생김

닫힌 stroke area를 먼저 만든다
  -> 붓털은 폭/경계/질감에만 영향
  -> 면적 침식으로 건조 표현
```

## 2. 현재 구현 상태

현재 코드는 `Main.java` 기준으로 닫힌 면 모델의 1차 검증 단계에 있다.

적용된 것:

- `BristleState`와 붓털 생성/업데이트 로직은 유지한다.
- 붓털별 trail/capsule deposit은 중단했다.
- spline 중심선의 각 샘플 구간마다 한 번만 닫힌 stroke envelope를 field에
  deposit한다.
- `halfWidth`는 1차 검증을 위해
  `BRISTLE_TUFT_RADIUS + BRISTLE_TIP_RADIUS` 기반 고정 폭을 사용한다.
- active trail segment 리스트 대신 half-resolution `float[] inkField`를 사용한다.
- 렌더링은 `inkField > inkFieldErosion` 조건으로 불투명 검정 픽셀을 표시한다.
- 건조는 `inkFieldErosion`이 증가하며 field threshold가 올라가는 방식이다.

현재 구조:

```text
입력 점
  -> Catmull-Rom spline 샘플
  -> 중심선 envelope deposit
  -> inkField에 SDF-like 값 저장
  -> erosion threshold로 보이는 면적 감소
```

현재 붓털의 역할:

- stroke 동안 상태는 업데이트된다.
- 하지만 현재 1차 검증에서는 최종 면을 직접 그리지 않는다.
- 이후 `halfWidth`, 경계 노이즈, 내부 질감 입력으로 다시 연결할 예정이다.

## 3. 붓털 모델 영역

초기에는 붓털 하나 또는 여러 붓털이 직접 footprint/trail을 남기는 방식이었다.

실험된 방향:

- 단일 원 footprint
- 여러 붓털의 capsule trail
- 붓털이 생성되고 소멸하는 transient bristle 모델
- stroke 시작 후 붓털 수가 점점 늘어나고, stroke 종료까지 유지되는 모델

중요한 결론:

- 붓털이 최종 선을 직접 그리면 lane이 생긴다.
- 붓털 offset이 stroke 동안 안정적이면 긴 평행선이 만들어진다.
- 붓털별 radius/lifetime을 조절해도 닫힌 면 목표에는 부족하다.
- 붓털은 최종 geometry가 아니라, 닫힌 면의 속성을 조절하는 입력이어야 한다.

앞으로 붓털이 담당할 역할:

1. **폭 결정**

   ```text
   halfWidth = baseWidth + projectedBristleSpread + pressureWidth
   ```

2. **경계 거칠기**

   ```text
   boundaryOffset = noise(strokeDistance, bristleSeed) * edgeStrength
   ```

3. **내부 질감**

   마른 붓 결, 미세한 끊김, 농도 차이를 만드는 texture 입력으로 사용한다.

4. **잉크 상태**

   붓털의 ink 값은 면을 찢는 데 쓰지 않고, 질감 강도나 경계 거칠기 변화에
   반영한다.

## 4. 선 생성 영역

현재 입력 점은 Catmull-Rom spline으로 보정된다.

해결된 문제:

- 빠른 이동 시 점 간격이 넓어 직선 조각처럼 보이는 문제
- 급격한 각도 변화에서 선이 끊기는 문제
- raw input을 그대로 쓰면 붓털 수만큼 각진 경로가 증폭되는 문제

현재 기준:

```text
raw pointer samples
  -> rolling Catmull-Rom window
  -> bounded resampling
  -> stroke centerline sample
```

앞으로 유지할 기준:

- spline reconstruction은 계속 사용한다.
- 닫힌 면 생성은 bristle별 경로가 아니라, 스무딩된 중심선을 기준으로 한다.
- 중심선 샘플 간격은 field deposit 비용과 품질의 핵심 튜닝값이다.

## 5. 트레일/건조 모델 영역

이전 모델:

```text
각 trail segment가 자기 radius를 줄임
```

문제:

- 모든 세그먼트가 동시에 줄면 선 전체가 갈라져 보인다.
- 랜덤 수명은 오히려 품질을 떨어뜨린다.
- FIFO 제거도 segment 경계가 드러나는 문제를 완전히 해결하지 못한다.

field 모델:

```text
trail segment를 직접 렌더하지 않음
coverage/SDF-like field에 deposit
field threshold를 올려 보이는 면적을 줄임
```

field 모델의 한계:

- 단순 `max()` union은 실제로 겹친 곳만 합친다.
- 붓털 lane 사이가 비어 있으면 field에서도 빈 공간이 남는다.
- 따라서 이것만으로는 “한 개의 닫힌 붓 선 면”이 보장되지 않는다.

현재 결론:

```text
여러 붓털 자국을 합쳐 닫힌 면처럼 보이게 하는 방식은 부족함
중심선 기반 닫힌 envelope를 먼저 생성해야 함
```

## 6. 닫힌 면 모델 영역

최신 핵심 모델이다.

새 모델:

```text
중심선
  -> 붓 전체 halfWidth 계산
  -> 닫힌 stroke envelope 생성
  -> area field에 deposit
  -> erosion으로 면적 감소
```

1차 구현:

- 중심선 segment를 넓은 capsule envelope로 deposit한다.
- `halfWidth`는 고정값으로 시작한다.
- 붓털은 아직 final area에 직접 영향을 주지 않는다.

이 방식의 목적:

- 선이 여러 lane으로 갈라지는 현상을 근본적으로 제거한다.
- 붓 선을 처음부터 한 개의 연결된 면으로 만든다.
- 이후 붓털 효과를 면 위의 질감/경계로 다시 올린다.

향후 개선:

- 붓털 분포를 사용해 `halfWidth`를 동적으로 계산
- 경계에 low-frequency noise 추가
- 내부에 bristle texture 추가
- local erosion 또는 cell birth time으로 건조 순서 조절

## 7. 렌더링/field 영역

현재 field:

```text
float[] inkField
PImage inkFieldImage
float inkFieldErosion
```

현재 deposit:

```text
field[cell] = max(field[cell], currentErosion + radius - distanceToCapsule)
```

현재 render:

```text
if field[cell] > erosion:
  draw black
else:
  transparent
```

장점:

- 개별 세그먼트 geometry를 유지하지 않아도 된다.
- 겹친 영역은 field에서 자연스럽게 병합된다.
- threshold 이동만으로 면적 축소를 표현할 수 있다.

단점:

- 현재는 전체 field를 매 프레임 순회한다.
- hard threshold라 edge anti-aliasing과 질감 표현이 부족하다.
- half-resolution upscaling 때문에 계단 현상이나 얇은 틈이 강조될 수 있다.

다음 렌더링 개선 후보:

- edge smoothstep
- full-res 또는 adaptive-res field 실험
- dirty bounds rendering
- tile field
- GPU texture deposit/render pass

## 8. 문제와 의사결정 기록

### 원형 끝 문제

초기 circle footprint 방식은 trail 끝에 원형 자국이 남았다.

결정:

- circle chain 대신 capsule segment로 이동했다.
- 이후 최종적으로는 segment 자체도 버리고 닫힌 envelope field로 이동했다.

### 빠른 이동 각짐 문제

입력 점 간격이 넓으면 곡선이 직선 조각으로 보였다.

결정:

- Catmull-Rom spline reconstruction을 적용했다.

### 붓털 lane 분리 문제

여러 붓털이 안정적인 offset을 유지하면 긴 평행 lane이 생겼다.

결정:

- 붓털을 최종 렌더 geometry로 쓰지 않는다.
- 중심선 기반 닫힌 면을 먼저 만든다.

### segment shrink 갈라짐 문제

각 segment가 독립적으로 줄어들면 선이 조각난다.

결정:

- segment radius shrink 모델은 최종 목표와 맞지 않는다.
- area field erosion으로 이동했다.

### field 내부 균열 문제

`max()` union field도 lane 사이가 떨어져 있으면 균열이 남았다.

결정:

- 후처리 closing은 임시 보정일 뿐이다.
- 최종 목표에는 닫힌 stroke envelope 모델이 더 적합하다.

## 9. 최적화 영역

현재는 검증 우선 구조다.

현재 비용:

```text
deposit: O(envelope bounds pixels)
render: O(field pixels)
```

단기 최적화:

- active bounds만 render
- field가 비어 있는 영역 skip
- window resize 시 field 보존 최소화

중기 최적화:

- tile field 도입
- `AreaTile` 단위로 max value, dirty flag, bounds 추적
- active tile만 update/render

장기 최적화:

- GPU texture field
- capsule ROI deposit shader
- threshold render shader
- tile mask 또는 dirty texture upload

대량 생성 판단 기준:

- 붓털 수가 늘어도 final geometry가 늘어나면 안 된다.
- 붓털은 중심선/폭/질감 계산에만 영향을 줘야 한다.
- field deposit 횟수는 bristle 수가 아니라 centerline sample 수에 가까워야 한다.

## 10. 다음 작업 순서

우선순위:

1. 현재 닫힌 envelope field가 실제로 한 개의 면으로 줄어드는지 시각 검증
2. `halfWidth`를 고정값에서 stroke 속도/압력 기반 값으로 변경
3. 붓털 분포를 `halfWidth` 계산에 다시 연결
4. 경계 노이즈 추가
5. 내부 붓털 질감 추가
6. local erosion 또는 birth time 실험
7. active bounds 최적화
8. tile field로 확장

현재 가장 중요한 검증 질문:

```text
붓털 lane을 직접 그리지 않고도,
닫힌 면 + 경계/질감만으로 원하는 붓 느낌을 만들 수 있는가?
```

이 질문이 해결되기 전에는 bristle별 trail 렌더링으로 돌아가지 않는다.

## 11. 닫힌 몸통 + 붓털 프린지 모델

현재 닫힌 면 모델은 선 전체가 하나의 면으로 줄어드는 문제는 해결했지만,
결과가 너무 균일해져서 하나의 둥근 마커처럼 보인다. 반대로 붓털별 trail을
다시 최종 geometry로 쓰면 선 전체가 여러 갈래로 갈라지는 과거 문제로 돌아간다.

따라서 최종 모델은 둘을 분리해야 한다.

```text
몸통(body): 하나의 닫힌 면으로 유지
프린지(fringe): 끝부분과 경계에서만 붓털 갈라짐 표현
```

핵심 원칙:

- stroke의 중심부와 대부분의 길이는 반드시 연결된 닫힌 면이다.
- 붓털 갈라짐은 stroke 시작/끝, 경계 바깥쪽, 마른 붓 구간에서만 허용한다.
- 내부를 길게 관통하는 흰 균열은 실패로 본다.
- 붓털은 면을 찢는 도구가 아니라, 끝부분/경계/질감을 만드는 보조 field다.

### 왜 현재 방식이 마커처럼 보이는가

현재 구현은 중심선 기준의 넓은 envelope를 `inkField`에 deposit한다.

```text
centerline envelope -> area field -> erosion
```

이 구조는 항상 연결된 닫힌 면을 만들기 때문에 선이 갈라지지 않는다. 하지만
반대로 붓털별 분기, 마른 끝, 경계의 섬세한 결도 사라진다. 즉 문제를 해결하는
과정에서 붓털의 시각적 정체성까지 제거된 상태다.

### 제안 구조

field를 두 종류로 나눈다.

```text
bodyField
  - 닫힌 면 담당
  - 현재 중심선 envelope deposit 유지
  - 느리게 erosion

fringeField
  - 붓털 끝 갈라짐 담당
  - 경계/끝부분에만 deposit
  - body보다 빠르게 erosion
```

렌더링:

```text
visible = bodyField > bodyErosion
       || fringeField > fringeErosion
```

이렇게 하면 body가 선의 연결성을 보장하고, fringe가 붓털 느낌을 되살린다.

### 프린지를 허용할 위치

프린지는 아무 곳에나 생기면 안 된다.

허용:

- stroke 시작 부분
- stroke 끝 부분
- 현재 커서 주변의 최신 구간
- bodyField 경계 근처 또는 바깥쪽
- pressure가 낮거나 ink가 부족한 구간

금지:

- stroke 중심부를 길게 가르는 내부 균열
- body를 둘로 나누는 긴 흰 틈
- stroke 전체 길이에 걸친 평행 lane

### 끝부분 갈라짐 방식

끝부분 갈라짐은 body를 찢어서 만들지 않는다. body는 조금 짧고 안정적인 닫힌
면으로 유지하고, 그 바깥에 bristle fringe를 얹는다.

```text
body end    = 중심선 끝보다 약간 안쪽
fringe end  = 실제 붓털 끝 위치
```

실시간 드로잉에서는 아직 최종 끝을 알 수 없으므로 현재 최신 N개 spline 구간을
임시 tip으로 취급한다. stroke가 계속 이어지면 그 구간은 body에 흡수되고,
mouse release 후 마지막 N개 구간만 실제 tip fringe로 남긴다.

### 구현 순서

1. 현재 `inkField`를 의미상 `bodyField`로 고정한다.
2. 별도 `fringeField`와 `fringeErosion`을 추가한다.
3. `depositClosedStrokeEnvelope()`는 bodyField에만 기록한다.
4. bristle loop에서 다시 bristle별 deposit을 하되 body가 아니라 fringeField에
   기록한다.
5. fringe radius는 bristle radius보다 작게 둔다.
6. fringe erosion rate는 body보다 빠르게 둔다.
7. render 단계에서 body와 fringe를 OR로 합친다.

### 튜닝 기준

초기값 제안:

```text
bodyHalfWidth = 현재 값 유지
fringeRadius = bristle.radius * 0.45..0.75
fringeErosionRate = bodyErosionRate * 1.5..3.0
tipLength = 80..160px
edgeBandWidth = 8..18px
```

성공 기준:

- 선의 몸통은 한 개의 닫힌 면처럼 보인다.
- 끝부분은 여러 붓털처럼 갈라질 수 있다.
- 중간 부분이 길게 찢어지지 않는다.
- 붓털 느낌은 되살아나지만, 이전처럼 전체 선이 lane으로 분리되지 않는다.

### 장기 모델

최종적으로는 다음 구조가 적합하다.

```text
ClosedStrokeBody
  centerline
  bodyField
  bodyErosion

BristleFringeLayer
  fringeField
  fringeErosion
  tipMask
  edgeMask

TextureLayer
  edgeNoise
  dryTexture
  bristleGrain
```

즉 “한 개의 붓 선”은 body가 책임지고, “붓다운 느낌”은 fringe와 texture가
책임진다.

### 1차 구현 상태

현재 `Main.java`에는 위 구조의 1차 버전이 적용되어 있다.

- 기존 `inkField`는 body field 역할을 한다.
- 새 `fringeField`는 외곽 링에 있는 붓털 흔적만 기록한다.
- body field는 중심선의 닫힌 capsule envelope를 저장한다.
- fringe field는 붓털별 capsule을 저장하지만, 중심부 붓털은 제외한다.
- 렌더링은 `bodyVisible || fringeVisible` 조건으로 합성한다.
- body erosion과 fringe erosion을 분리했고, fringe가 더 빠르게 사라진다.
- fringe는 시각적 반경과 수명을 분리했다. 얇은 붓털일수록 field에 더 큰
  persistence depth를 저장해, 굵기는 얇게 유지하면서도 너무 빨리 사라지지
  않도록 한다.
- 얇은 fringe에는 최소 표시 반경을 적용한다. 아주 얇은 붓털도 field에 의미
  있는 footprint를 남기도록 하되, 굵은 붓털의 현재 크기는 유지한다.
- segment-local 방향성 persistence는 제거했다. 각 segment의 앞쪽 cap만 살아남아
  점무늬가 생기는 부작용이 있었기 때문이다.
- fringe deposit은 시뮬레이션용 붓털 위치와 별도 경로를 사용한다. 진행방향
  앞뒤 offset을 줄여 body와 과하게 분리된 얇은 역방향 경로를 만들지 않도록 한다.
- 최신 튜닝에서는 붓털 footprint를 전반적으로 키우고, 중심 body half width는 줄였다.
  붓털 질감이 더 드러나고 닫힌 중심 면이 덜 지배적으로 보이도록 하기 위함이다.
- field 렌더링에는 경계 anti-aliasing을 적용했다. 수명 field와 별도로 coverage
  field를 저장해, 선 내부는 불투명하게 유지하면서 threshold 근처의 경계 픽셀만
  부분 alpha로 처리한다.

현재 의도:

```text
bodyField   -> 선 전체가 하나의 닫힌 면으로 유지되도록 보장
fringeField -> 끝부분과 외곽에서만 붓털 갈라짐을 표현
thin fringe -> 최소 표시 반경 + 더 깊은 persistence로 오래 유지
fringe path  -> 앞뒤 offset을 축소한 별도 deposit 경로 사용
edge AA      -> coverage field 기반으로 경계 픽셀만 부드럽게 합성
```

이 방식은 기존의 “완전히 하나의 원형 덩어리처럼 보이는 문제”를 줄이면서,
이전 bristle lane 방식의 “선 전체가 갈라지는 문제”를 피하기 위한 절충안이다.
