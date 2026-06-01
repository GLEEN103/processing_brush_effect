# 얇은 붓털 양방향 소멸 문제 개선안

## 관찰

작은 붓털이 만든 얇은 선이 중간에서 끊기고, 끊긴 조각들이 양쪽 끝에서 동시에
줄어드는 현상이 보인다.

이 현상은 얇은 붓털의 수명이 짧아서만 생기는 문제가 아니다. 현재 field 모델이
붓털 trail을 여러 개의 독립 capsule로 저장하고, 각 capsule을 같은 threshold로
침식하기 때문에 생긴다.

## 현재 구조의 원인

현재 fringe deposit은 다음 구조다.

```text
bristle segment
  -> capsule SDF coverage
  -> fringeField = max(fringeField, erosion + signedCoverage + persistence)
  -> render: fringeField > fringeErosion
```

`signedCoverage`는 capsule 중심선에서 가장 크고, 가장자리와 양끝 cap에서 작다.
따라서 erosion threshold가 올라가면 하나의 capsule은 다음처럼 줄어든다.

```text
양끝 cap + 양쪽 가장자리
  -> 동시에 줄어듦
  -> 얇은 선은 중간 조각만 남거나, 조각 단위로 끊김
```

즉 지금 모델은 붓털 선을 “시간 순서가 있는 선”으로 보지 않고, “독립된 작은
도형들의 합”으로 본다. 그래서 먼저 생성된 부분부터 사라지는 것이 아니라, 각
도형의 바깥쪽 경계가 동시에 침식된다.

## 왜 얇은 붓털에서 더 잘 보이는가

굵은 body는 여러 deposit이 겹치고 반경이 크기 때문에 capsule 단위 침식이 잘
드러나지 않는다.

반대로 얇은 fringe는 다음 조건 때문에 문제가 노출된다.

- 반경이 작다.
- body와 겹치지 않는 외곽에 있다.
- persistence boost 때문에 더 오래 보인다.
- 각 bristle path가 독립적으로 남는다.

그래서 “붓털이 자연스럽게 말라간다”보다 “작은 선 조각들이 양방향으로 닳는다”는
느낌이 난다.

## 목표

- 얇은 붓털 trail은 먼저 생성된 부분부터 사라져야 한다.
- 각 capsule의 양끝이 동시에 줄어드는 느낌을 줄인다.
- body field의 닫힌 면 모델은 유지한다.
- 대량 생성 비용을 크게 늘리지 않는다.

## 후보 1: segment 내부 방향성 depth 추가

가장 작은 변경이다. capsule deposit 시 segment 내부 좌표 `segmentT`를 사용해,
새로운 쪽이 더 깊게 저장되도록 한다.

```text
fieldDepth = signedCoverage
           + persistenceDepth
           + segmentT * directionalDepth
```

이렇게 하면 같은 capsule 안에서도 뒤쪽보다 앞쪽이 더 오래 남는다.

장점:

- 구현이 작다.
- field 배열을 추가하지 않는다.
- 현재 구조를 거의 유지한다.

단점:

- 각 segment마다 local `0..1` gradient가 반복되므로 긴 trail 전체의 순서를
  완벽하게 표현하지는 못한다.
- segment 경계에서 약한 톱니형 수명 패턴이 생길 수 있다.

이 방식은 1차 완화책으로 적합하다.

## 후보 2: bristle별 누적 거리 기반 directional depth

더 나은 방식은 segment-local `segmentT`가 아니라 붓털별 누적 이동 거리 또는
stroke distance를 사용해 depth를 계산하는 것이다.

```text
globalTrailT = bristle.travelAtCell
fieldDepth = signedCoverage + persistence + globalTrailTBasedDepth
```

의미:

```text
먼저 생성된 trail cell -> 얕음
나중에 생성된 trail cell -> 깊음
```

그러면 erosion이 올라갈 때 전체 bristle trail이 오래된 부분부터 순차적으로
사라진다.

장점:

- “먼저 생성된 부분부터 사라진다”는 목표에 가장 잘 맞는다.
- 양방향 소멸 느낌이 크게 줄어든다.

단점:

- 현재 field 값 하나만으로는 cell의 방향/생성 순서를 명확히 추적하기 어렵다.
- bristle별 누적 distance를 deposit 함수에 넘기고, depth 범위를 잘 clamp해야 한다.

현 단계에서 실용적인 형태:

```text
deposit start depth = persistenceDepth * 0.35
deposit end depth   = persistenceDepth * 1.25
```

이렇게 하면 segment 단위이긴 하지만, 다음 segment가 더 늦게 deposit되므로 실제로는
상당히 자연스럽게 순차 소멸된다.

## 후보 3: 얇은 붓털 전용 trail primitive 유지

field에 바로 합치지 않고, 얇은 붓털만 짧은 trail primitive 목록으로 유지한다.

```text
HairlineTrail
  points
  birthDistance
  radius
  lifetime
```

렌더 시에는 오래된 point부터 제거하고, 남은 polyline만 field에 deposit한다.

장점:

- 방향성 수명 제어가 가장 정확하다.
- “앞에서부터 사라짐”, “뒤에서부터 사라짐”, “중간 유지” 같은 룰을 명확히 만들 수 있다.

단점:

- 저장할 trail 데이터가 늘어난다.
- 매 프레임 재deposit 또는 dirty update 전략이 필요하다.
- 지금 단계에서는 구현 복잡도가 크다.

대량 생성을 고려하면 아직은 과하다.

## 추천안

지금은 후보 1과 후보 2 사이의 절충안을 추천한다.

```text
Directional fringe depth
  - field 배열은 그대로 유지
  - deposit 함수에 directionalDepth 옵션 추가
  - fringe deposit에만 적용
  - segment 앞쪽이 뒤쪽보다 오래 살아남게 함
```

구체안:

```text
FRInGE_DIRECTIONAL_PERSISTENCE = 0.75

localDepthScale = lerp(0.35, 1.25, segmentT)
effectivePersistence = persistenceDepth * localDepthScale
```

기대 효과:

- 얇은 선이 양끝에서 동시에 먹히는 느낌이 줄어든다.
- 먼저 생성된 쪽이 더 빨리 사라진다.
- 새로 생성된 쪽은 더 오래 남아 진행 방향이 읽힌다.
- field 배열을 늘리지 않아 대량 생성 비용은 거의 유지된다.

## 구현 위치

현재 수정 지점은 `depositCapsuleToField()`다.

현재:

```java
field[index] = max(field[index], erosion + signedCoverage + persistenceDepth);
```

개선:

```java
float persistenceScale = lerp(0.35f, 1.25f, segmentT);
field[index] = max(field[index], erosion + signedCoverage + persistenceDepth * persistenceScale);
```

단, body field에는 적용하면 안 된다. body는 닫힌 면으로 안정적으로 줄어드는 것이
목표이므로, directional persistence는 fringe field 전용 옵션으로 넣어야 한다.

## 이후 단계

이 개선 후에도 조각 단위가 보이면 다음 단계로 넘어간다.

1. fringe segment 길이를 더 짧게 resample한다.
2. bristle별 누적 distance를 persistence에 반영한다.
3. 얇은 붓털 전용 `hairlineField` 또는 trail primitive로 분리한다.

