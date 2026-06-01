# 얇은 fringe 역방향 진행 및 점무늬 아티팩트 분석

## 관찰

최근 상태에서는 두 문제가 동시에 보인다.

- 얇은 fringe 선이 붓 진행 방향과 반대로 진행하는 것처럼 보인다.
- 일부 얇은 선이 연속된 선이 아니라 점 또는 짧은 파편처럼 보인다.

이전 개선안은 `isForwardFringeSegment()`와 directional persistence를 추가하는
방식이었다. 그러나 이미지 기준으로는 역방향 문제가 유지되고, 점무늬 아티팩트가
추가되었다.

## 왜 방향 필터가 역방향 문제를 해결하지 못했는가

현재 방향 필터는 다음만 검사한다.

```java
float forward = dot(normalize(bx - ax), strokeTangent);
return forward >= threshold;
```

즉 "해당 segment가 현재 stroke tangent와 같은 방향으로 움직였는가"만 본다.

하지만 이미지의 역방향처럼 보이는 선은 실제 segment 벡터가 완전히 뒤로 향해서
생기는 문제가 아니다. 더 큰 원인은 붓털 위치 계산 자체다.

현재 fringe 위치는 다음 구조로 계산된다.

```java
position = center
         + normal  * bristle.restOffsetX
         + tangent * bristle.restOffsetY
```

`restOffsetY`는 진행 방향 앞뒤 offset이다. 이 값이 양수면 붓털이 중심보다 앞에
있고, 음수면 뒤에 있다. 직선에서는 문제가 덜하지만 곡선에서는 tangent가 계속
회전한다. 그러면 같은 붓털의 이전 위치와 현재 위치를 연결한 경로가 body와 다른
별도 곡선을 만들고, 이 곡선이 마치 역방향으로 긁힌 선처럼 보인다.

즉 문제의 본질은 다음이다.

```text
segment 방향이 뒤로 감
  X

붓털의 longitudinal offset이 커서 body와 다른 경로를 만들고,
그 경로가 오래 남아 역방향/분리된 선처럼 보임
  O
```

따라서 dot product 필터는 일부 극단적인 역방향 segment만 막을 수 있고, 실제로
보이는 대부분의 분리 경로는 통과시킨다.

## 왜 점무늬가 생겼는가

directional persistence는 segment 내부의 `segmentT`를 사용한다.

```text
뒤쪽 segmentT=0   -> persistence 낮음
앞쪽 segmentT=1   -> persistence 높음
```

이 방식은 "앞쪽이 더 오래 남는다"는 의도였지만, field erosion이 진행되면 각
segment의 앞쪽 cap만 살아남는다.

결과:

```text
segment 1 앞쪽 cap 생존
segment 2 앞쪽 cap 생존
segment 3 앞쪽 cap 생존
...

=> 연속선이 아니라 점/파편처럼 보임
```

즉 directional persistence를 segment-local로 주면 긴 trail의 방향성을 만드는 것이
아니라, 각 segment마다 수명 peak가 반복된다. 이것이 점무늬의 직접 원인이다.

## 현재 개선안의 실패 지점

이전 가정:

```text
역방향처럼 보이는 선 = 실제 bristle segment가 역방향으로 deposit됨
```

실제 문제:

```text
역방향처럼 보이는 선 = 붓털의 앞뒤 offset이 큰 별도 경로가 body 밖에 오래 남음
```

이전 처방:

```text
forward dot이 낮은 segment를 제거
segment 앞쪽 persistence를 강화
```

부작용:

```text
일부 segment는 제거되어 끊김
남은 segment는 앞쪽 cap만 오래 살아 점무늬 발생
```

## 개선 방향

### 1. segment-local directional persistence 제거

점무늬의 직접 원인이므로 먼저 제거해야 한다.

fringe도 일단 균일 persistence로 되돌린다.

```text
field = erosion + signedCoverage + persistenceDepth
```

방향성 소멸이 필요하면 segment-local `segmentT`가 아니라 bristle 전체 trail의
생성 순서를 사용해야 한다. 지금 단계에서 segment-local gradient는 품질이 좋지 않다.

### 2. hard skip 방향 필터 완화 또는 제거

`isForwardFringeSegment()`는 일부 선을 통째로 누락시켜 파편화를 만들 수 있다.

권장:

- 완전 제거하거나
- 아주 극단적인 역방향만 제거하도록 threshold를 낮춘다.

예:

```text
FRINGE_MIN_FORWARD_DOT = -0.15
```

하지만 핵심 해결책은 이 필터가 아니다.

### 3. fringe deposit용 longitudinal offset을 줄인다

핵심은 `restOffsetY` 영향 축소다.

현재:

```java
offset = normal * restOffsetX + tangent * restOffsetY
```

개선:

```java
fringeOffset = normal * restOffsetX
             + tangent * restOffsetY * FRINGE_LONGITUDINAL_SCALE
```

추천값:

```text
FRINGE_LONGITUDINAL_SCALE = 0.2 ~ 0.35
```

이렇게 하면 붓털 분포는 여전히 원형 기반의 다양성을 갖지만, fringe가 body와 다른
앞뒤 경로를 과하게 만들지 않는다.

### 4. 앞쪽 offset은 더 강하게 제한한다

실제 붓털 trail은 대체로 붓 진행 방향 뒤쪽으로 끌리는 것이 자연스럽다. 중심보다
앞쪽에 있는 얇은 fringe가 오래 남으면 역방향처럼 보이기 쉽다.

따라서 fringe deposit에 한해서는 `restOffsetY`의 앞쪽 성분을 줄인다.

```java
float longitudinal = bristle.restOffsetY;
if (longitudinal > 0.0f) {
    longitudinal *= FRINGE_FORWARD_OFFSET_SCALE;
} else {
    longitudinal *= FRINGE_BACK_OFFSET_SCALE;
}
```

추천값:

```text
FRINGE_FORWARD_OFFSET_SCALE = 0.1
FRINGE_BACK_OFFSET_SCALE = 0.35
```

이렇게 하면 "앞에서 뒤로 긁힌 듯한" 얇은 선이 줄어든다.

## 추천 구현 순서

1. directional persistence를 제거한다.
2. `FRINGE_MIN_FORWARD_DOT`을 완화하거나 필터를 제거한다.
3. fringe deposit 위치 계산에서 `restOffsetY`를 축소한다.
4. 특히 앞쪽 `restOffsetY > 0`은 더 강하게 축소한다.

## 적용 상태

현재 구현은 위 순서를 반영한다.

- segment-local directional persistence를 제거했다.
- hard forward filter threshold를 `-0.15`로 완화했다.
- fringe deposit은 시뮬레이션 bristle trail과 별도의 `fringeTrailX/Y`를 사용한다.
- fringe deposit에서 앞쪽 `restOffsetY > 0`은 `0.1`배, 뒤쪽 `restOffsetY < 0`은
  `0.35`배만 반영한다.
- fringe 선별도 실제 deposit offset 기준으로 계산한다.

## 기대 결과

- 점무늬가 줄어든다.
- 얇은 fringe가 body와 과하게 분리된 역방향 경로를 만들 가능성이 줄어든다.
- body field의 닫힌 면 구조는 유지된다.
- field 배열을 추가하지 않으므로 대량 생성 비용은 거의 그대로다.

## 다음 단계

위 개선 후에도 역방향 fringe가 남으면 다음 단계는 bristle render path를 별도로
보간하는 것이다.

```text
simulation bristle position
render fringe position
```

두 위치를 분리하면 bristle 상태는 계속 원형 분포로 유지하되, 실제 fringe deposit은
body 경계 근처의 안정적인 경로에만 남길 수 있다.

## 추가 관찰: 최초 스트로크에서만 보이는 얇은 선 역방향 소멸

첨부 이미지 기준으로 남은 문제는 일반적인 fringe 역방향 문제가 아니라, 선을
처음 그을 때만 나타나는 초기화 구간 아티팩트에 가깝다.

증상:

- 굵은 body 바깥에 얇은 fringe 선이 잠깐 독립적으로 남는다.
- 그 얇은 선이 진행 방향과 반대로 사라지는 것처럼 보인다.
- 같은 스트로크가 어느 정도 진행된 뒤에는 같은 현상이 훨씬 덜 보인다.

## 왜 최초 구간에서만 생기는가

현재 `StrokeState`는 시작점 샘플을 두 번 넣어 Catmull-Rom spline의 시작 조건을
만든다.

```java
rawSamples.add(new InputSample(x, y, time));
rawSamples.add(new InputSample(x, y, time));
```

따라서 첫 번째로 실제 처리되는 spline span은 다음 형태가 된다.

```text
p0 = 시작점
p1 = 시작점
p2 = 첫 이동점
p3 = 다음 이동점
```

이 구간에서는 bristle/fringe trail의 이전 위치도 아직 없다.

```java
if (bristle.hasFringeTrailPosition) {
    fringeAx = bristle.fringeTrailX;
    fringeAy = bristle.fringeTrailY;
} else {
    bristle.hasFringeTrailPosition = true;
}
```

즉 최초 fringe segment는 안정된 이전 trail에서 이어지는 것이 아니라, 첫 tangent와
초기 bristle offset만으로 바로 생성된다. 이때 붓털은 수명 초반이라 반경이 가장
얇고, 동시에 `fringePersistenceDepth()`는 얇은 붓털일수록 더 큰 persistence를
준다.

결과:

```text
초기 구간
  -> 얇은 fringe 생성
  -> 얇기 때문에 persistence boost가 큼
  -> body 바깥에 독립 선처럼 오래 남음
  -> field erosion 때문에 역방향으로 먹히는 것처럼 보임
```

이후 구간에서는 `fringeTrailX/Y`가 이미 잡혀 있으므로 fringe가 이전 위치와 이어진다.
그래서 같은 문제가 반복되기보다, 시작부에서만 유독 잘 보인다.

## 왜 역방향으로 사라지는 것처럼 보이는가

현재 `fringeField`는 선의 생성 순서를 저장하지 않는다. 각 bristle segment를 capsule
footprint로 field에 합치고, 이후에는 global erosion threshold로 보이는 부분을 줄인다.

```java
field[index] = max(field[index], erosion + signedCoverage + persistenceDepth);
```

이 모델에서 소멸 순서는 다음이 아니다.

```text
먼저 생성된 점부터 사라짐
```

실제 소멸 순서는 다음에 가깝다.

```text
capsule 안에서 field depth가 얕은 부분부터 사라짐
```

초기 얇은 fringe는 body와 분리되어 있고, persistence가 크게 들어가며, capsule 단위의
SDF 침식만 적용된다. 그래서 사용자가 보는 시각적 결과는 “방향을 가진 붓털이 오래된
쪽부터 마른다”가 아니라 “얇은 독립 선이 이상한 방향으로 깎인다”에 가깝다.

## 해결 방향

이 문제는 전체 fringe 모델을 바꾸기보다, 초기 구간의 fringe deposit을 별도로
다루는 것이 가장 작고 직접적인 해결책이다.

### 1. stroke 시작 ramp 동안 fringe deposit을 막거나 약하게 한다

가장 직접적인 수정이다.

```text
if stroke.distance < FRINGE_START_DISTANCE:
    fringe를 deposit하지 않음
```

추천 시작값:

```text
FRINGE_START_DISTANCE = 24px ~ 40px
```

장점:

- 최초 spline/span 초기화 아티팩트를 직접 제거한다.
- body field는 그대로 유지된다.
- fringe의 일반 구간 표현에는 거의 영향을 주지 않는다.

단점:

- 스트로크 시작부의 매우 짧은 bristle 갈라짐은 줄어든다.
- 시작부에도 붓털 결을 강하게 원한다면 너무 큰 값은 피해야 한다.

### 2. fringe persistence만 ramp-in 한다

fringe 자체는 남기되, 시작부 persistence boost를 서서히 켠다.

```text
startT = smoothstep(0, FRINGE_START_DISTANCE, stroke.distance)
effectivePersistence = fringePersistenceDepth(bristle) * startT
```

추천:

```text
FRINGE_START_DISTANCE = 40px ~ 80px
```

장점:

- 시작부 fringe가 완전히 사라지지 않는다.
- 얇은 선이 body 바깥에 오래 남는 문제만 줄인다.

단점:

- 아주 얇은 초기 선 자체는 여전히 잠깐 보일 수 있다.
- skip보다 튜닝 변수가 조금 더 많다.

### 3. 첫 fringe trail 위치는 deposit하지 않고 seed만 한다

`hasFringeTrailPosition == false`인 첫 segment는 deposit하지 않고, `fringeTrailX/Y`만
설정한다.

```text
첫 fringe segment:
  deposit X
  fringeTrailX/Y만 저장

두 번째 fringe segment부터:
  이전 fringeTrailX/Y에서 현재 위치로 deposit
```

장점:

- 초기 “갑자기 생기는 독립 fringe segment”를 제거한다.
- 원인에 매우 직접적이다.

단점:

- 첫 구간 fringe가 항상 하나 빠진다.
- 그래도 이후 몇 px 동안 persistence가 과하면 약한 잔상이 남을 수 있다.

## 추천 구현 순서

1. `hasFringeTrailPosition == false`인 최초 fringe segment는 deposit하지 않고
   trail 위치만 초기화한다.
2. 그래도 시작부 얇은 선이 남으면 `stroke.distance` 기반으로 fringe persistence를
   ramp-in 한다.
3. 여전히 거슬리면 `FRINGE_START_DISTANCE` 이전에는 fringe deposit 자체를 skip한다.

가장 보수적인 1차안:

```text
첫 fringe segment는 seed-only 처리
FRINGE_START_DISTANCE = 32px
startT = smoothstep(0, FRINGE_START_DISTANCE, stroke.distance)
persistenceDepth *= startT
```

이 조합은 초기화 아티팩트만 줄이고, stroke 중반 이후의 fringe 표현은 거의 유지한다.

## 판단 기준

성공 기준:

- 선을 처음 그을 때 body 바깥의 독립적인 얇은 선이 남지 않는다.
- fringe가 시작부에서 갑자기 튀어나오지 않는다.
- 중반 이후의 외곽 bristle 질감은 유지된다.
- 소멸이 alpha fade처럼 보이지 않고, 여전히 field erosion처럼 면적이 줄어든다.

실패 신호:

- 시작부가 지나치게 둥근 마커처럼 보인다.
- 시작부에서 붓털 질감이 완전히 사라진다.
- seed-only 처리 후에도 얇은 선이 body와 멀리 분리되어 오래 남는다.
