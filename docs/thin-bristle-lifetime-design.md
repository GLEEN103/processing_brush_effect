# 얇은 붓털 수명 보정 설계

## 문제

현재 굵은 붓털이 만드는 선의 표현은 적절하다. 문제는 얇은 붓털이다.

얇은 붓털은 시각적으로는 좋은 다양성을 만들지만, 너무 빨리 사라져서 결과적으로
표현에 기여하지 못하거나, 잠깐 보였다 사라지는 노이즈처럼 느껴진다.

현재 구조에서 이 문제가 생기는 이유는 다음과 같다.

```text
보이는 반경이 작음
  -> field에 저장되는 signedCoverage도 작음
  -> fringe erosion threshold가 빠르게 따라잡음
  -> 얇은 선이 바로 사라짐
```

이미 `fringePersistenceDepth()`로 시각적 반경과 수명을 분리했지만, 아직 얇은
붓털이 충분히 살아남지 못한다. 즉 현재 boost는 방향은 맞지만 효과가 약하거나,
반경 보정 없이 수명만 늘려서 선이 너무 가늘게 남는 문제가 있다.

## 목표

- 굵은 붓털의 현재 느낌은 유지한다.
- 얇은 붓털은 너무 빨리 사라지지 않게 한다.
- 얇은 붓털을 전부 굵게 만들어 다양성을 잃지는 않는다.
- 대량 생성 비용을 늘리지 않는다.

## 전제

얇은 붓털 문제는 하나의 값으로 해결하지 않는 것이 좋다.

```text
radius        = 실제 보이는 굵기
persistence   = 얼마나 오래 살아남는지
minimum mark  = 너무 가늘어 의미 없는 선을 방지하는 하한
```

이 세 가지를 분리해야 한다.

## 후보 1: 얇은 붓털 최소 반경 보정

얇은 붓털의 실제 deposit 반경에 하한을 둔다.

```text
visualRadius = max(bristle.radius * FRINGE_RADIUS_SCALE, FRINGE_MIN_VISIBLE_RADIUS)
```

장점:

- 얇은 선이 실제로 더 잘 보인다.
- field coverage도 같이 커져서 자연스럽게 더 오래 산다.
- 구현이 단순하다.

단점:

- 너무 높게 잡으면 얇은 붓털 다양성이 사라진다.
- 굵은 붓털과 얇은 붓털의 차이가 줄어든다.

추천값:

```text
FRINGE_MIN_VISIBLE_RADIUS = 2.2px ~ 3.5px
```

## 후보 2: 얇은 붓털 persistence boost 강화

현재 방식처럼 반경은 유지하고 field depth만 더한다.

```text
thinness = 1 - radiusT
persistence = minDepth + maxDepth * curve(thinness)
```

개선할 점은 curve를 더 공격적으로 만드는 것이다.

현재처럼 `thinness * thinness`를 쓰면 중간 두께 붓털은 boost가 작다. 얇은 붓털만
확실히 살리고 싶다면 다음처럼 하한과 감마를 조정한다.

```text
persistence = lerp(minDepth, maxDepth, pow(thinness, 1.4))
```

장점:

- 얇은 선의 굵기는 유지된다.
- 대량 생성 비용이 늘지 않는다.
- 굵은 붓털에 거의 영향이 없다.

단점:

- 선이 아주 얇은 상태로 오래 남으면 잔상처럼 보일 수 있다.
- 지나치면 “마르는” 느낌보다 “버티다가 사라지는” 느낌이 난다.

추천값:

```text
FRINGE_MIN_PERSISTENCE_DEPTH = 6.0
FRINGE_MAX_PERSISTENCE_DEPTH = 28.0
curve = pow(thinness, 1.4)
```

## 후보 3: 얇은 붓털 전용 erosion rate

`fringeField`를 하나 더 나눠서 얇은 붓털만 느리게 사라지게 한다.

```text
fringeField     -> 보통/굵은 붓털
hairlineField   -> 얇은 붓털
```

장점:

- 가장 제어력이 높다.
- 얇은 붓털과 굵은 붓털의 수명 곡선을 완전히 다르게 만들 수 있다.

단점:

- field 배열과 렌더 합성 비용이 늘어난다.
- 아직 튜닝 단계에서는 구조가 과하다.

이 방식은 지금 당장보다 다음 단계에 적합하다.

## 추천안

현재 단계에서는 후보 1과 후보 2를 같이 적용하는 것이 가장 좋다.

```text
1. 얇은 붓털에 아주 낮은 최소 반경을 둔다.
2. 얇은 붓털 persistence boost를 강화한다.
3. 굵은 붓털에는 거의 영향이 없도록 radiusT 기반으로 보정한다.
```

추천 파라미터:

```text
FRINGE_MIN_VISIBLE_RADIUS = 2.6
FRINGE_MIN_PERSISTENCE_DEPTH = 6.0
FRINGE_MAX_PERSISTENCE_DEPTH = 28.0
FRINGE_PERSISTENCE_CURVE = 1.4
```

예상 효과:

- 얇은 붓털이 화면에 실제로 기여한다.
- 굵은 붓털의 현재 표현은 유지된다.
- 얇은 선이 너무 빨리 끊기거나 사라지는 느낌이 줄어든다.
- field 배열을 추가하지 않으므로 대량 생성 비용은 거의 그대로다.

## 구현 메모

`depositBristleFringe()`에서 반경 계산을 다음 구조로 바꾼다.

```text
rawRadius = bristle.radius * FRINGE_RADIUS_SCALE
radius = max(rawRadius, FRINGE_MIN_VISIBLE_RADIUS)
```

`fringePersistenceDepth()`는 다음 구조로 바꾼다.

```text
thinness = 1.0 - radiusT
boostT = pow(thinness, FRINGE_PERSISTENCE_CURVE)
return lerp(FRINGE_MIN_PERSISTENCE_DEPTH, FRINGE_MAX_PERSISTENCE_DEPTH, boostT)
```

이 변경은 굵은 붓털보다 얇은 붓털에 집중적으로 작동한다.

