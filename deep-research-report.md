# 자연스러운 붓 이펙트를 위한 기술과 구현 사례

## Executive Summary

Processing/Java에서 **실용성과 품질의 균형이 가장 좋은 출발점**은 `연속 입력 → 거리·시간 기반 재샘플링 → dab 스탬핑 또는 외곽 폴리곤 생성 → 오프스크린 버퍼 합성` 구조입니다. 이 접근은 MyPaint/libmypaint·Krita가 실제로 채택하는 “stroke = dab들의 연속” 모델과 잘 맞고, Hokusai와 qtmypaint가 보여주듯이 **타일 기반 surface + in-flight brush state**로 확장하기 쉽습니다. Processing 쪽에서는 `createGraphics()`로 오프스크린 `PGraphics`를 만들고, GPU 가속이 필요할 때는 `P2D`/`P3D`에서 `PShader`를 붙이는 것이 정석입니다. citeturn24view0turn40view1turn35view0turn8view0turn9view3turn6view10turn13view0turn13view2

**자연스러움**은 단일 기법 하나로 해결되지 않습니다. 가장 효과적인 조합은 `elliptical dab angle/ratio`, `direction filter`, `offset by random/speed`, `tracking noise`, `brush texture`, `scatter`, `smudge pickup`, `bristle random offset`를 레이어처럼 쌓는 방식입니다. MyPaint/Hokusai는 압력·속도·기울기·방향·stroke input을 세밀하게 다루고, Krita의 Color Smudge/Bristle 엔진은 색 끌어오기, spacing에 따른 smear/dulling, 잉크 고갈과 bristle trail을 실전적으로 보여줍니다. Processing의 `noise()`는 이런 변주를 **유기적인 저주파 변동**으로 넣기에 적합합니다. citeturn40view2turn40view1turn9view0turn9view1turn38search0turn39view0turn6view12

**점점 얇아지고 옅어지는 효과**는 pressure만으로는 부족하고, `pressure + velocity + time + stroke progress + ink supply`를 함께 써야 더 자연스럽습니다. perfect-freehand는 실제 pressure가 없을 때도 입력점 간 거리로 pressure를 시뮬레이션하고 taper를 줄 수 있으며, MyPaint는 speed gamma/slowness, opacity-by-pressure, stroke duration/hold time을 제공하고, Krita Bristle은 잉크 고갈을 시간에 따라 opacity/saturation으로 시뮬레이션합니다. citeturn20view3turn20view4turn40view1turn40view0turn39view0

**고급 물리 시뮬레이션**은 품질은 매우 높지만 비용이 큽니다. Microsoft의 Project Gustav 계열 연구는 데이터 기반 3D brush deformation과 detail-preserving pickup map을 통해 물리 브러시를 더 빠르게 만들었고, Wetbrush는 bristle 수준의 brush–paint–canvas 상호작용을 GPU에서 실시간으로 시뮬레이션했습니다. 반면 MoXi와 고전적 watercolor 연구는 흡수지/글레이즈/유체 확산까지 다룹니다. 따라서 Production 우선순위는 보통 **dab 엔진 → smudge/bristle hybrid → GPU shader → 3D/wet-media physics** 순서가 합리적입니다. citeturn37view0turn6view9turn6view6turn30search0turn6view8

## 평가 기준과 결론

아래 표는 질문의 네 가지 요구 조건을 기준으로, Processing/Java 관점에서 어떤 계층을 먼저 구현하는 것이 가장 효과적인지 정리한 것입니다. 마지막 열의 평가는 공개 문서와 논문이 제시한 구조를 바탕으로 한 **설계 우선순위 판단**입니다. citeturn24view0turn40view1turn39view0turn25view0turn15view0turn37view0turn6view6turn30search0turn6view8

| 접근 계층 | 연속 스트로크 | 자연스러움 | 얇아짐·옅어짐 | 대량 생성 성능 | Processing/Java 적합도 | 권장도 |
|---|---|---|---|---|---|---|
| **dab 엔진 + 재샘플링** | 매우 좋음. spacing·dabs-per-radius·spline/outline로 제어 가능. citeturn24view0turn40view1turn6view3 | 기본은 단조롭지만 texture/jitter를 추가하면 충분히 좋아짐. citeturn40view1turn22view0turn6view12 | pressure/speed/stroke input 매핑이 쉬움. citeturn40view0turn40view2 | 타일링·배칭·멀티스레딩과 궁합이 좋음. citeturn25view0turn35view0turn9view3 | 매우 높음. | **최우선** |
| **outline 폴리곤 엔진** | 매우 좋음. perfect-freehand식 spline+outline이 강점. citeturn6view3turn20view3 | 잉크/펜 감성엔 좋지만 wet brush 질감은 별도 처리 필요. citeturn20view4turn22view0 | taper 구현이 쉬움. citeturn20view3turn20view4 | fill 한 번으로 끝나서 효율적이나 smear/pickup은 약함. citeturn20view2turn15view0 | 높음. | 높음 |
| **smudge/bristle hybrid** | dab 엔진 위에서 안정적으로 확장 가능. citeturn38search0turn39view0 | 매우 좋음. 색 끌어오기, bristle trail, depletion 가능. citeturn38search0turn39view0 | time-based ink depletion과 soak가 강점. citeturn39view0 | spacing·tile·ROI 제어를 잘해야 함. citeturn38search0turn25view0 | 중상. | **두 번째 단계** |
| **GPU 세그먼트/셰이더 엔진** | 좋음. 세그먼트 단위 stroke와 post-pass 강점. citeturn15view0turn13view0 | texture/noise/smudge를 GPU에서 국소적으로 처리 가능. citeturn13view3turn6view12 | 진행도, 건조도, 잉크량 LUT 적용이 쉬움. citeturn13view3turn40view0 | 대량 생성에 가장 유리함. JCGT는 단일 GPU draw call과 `O(NM)`를 제시. citeturn15view0 | 높음. 단 `P2D/P3D` 필요. citeturn13view0turn13view1 | **대량 생성 시 필수** |
| **3D brush / wet-media physics** | 이론적으로 최고 수준. citeturn37view0turn6view6turn30search0turn6view8 | 가장 높음. bristle·유체·종이 상호작용까지 표현. citeturn6view6turn15view3turn30search0turn6view8 | 물감 공급/건조/침투까지 확장 가능. citeturn6view6turn30search0turn6view8 | 비용이 큼. ROI 축소나 고급 모드 분리가 필요. citeturn6view6turn37view0 | 낮음~중간. | **최종 R&D 단계** |

결론적으로, 질문의 우선순위를 그대로 반영하면 **libmypaint/MyPaint/Krita 스타일의 타일 기반 dab 엔진**이 가장 먼저 구현되어야 하고, 그 위에 **Color Smudge/Bristle 아이디어**를 얹는 것이 실용적입니다. perfect-freehand는 연속성과 taper를 빠르게 확보하는 데 매우 유용하지만, 그 자체만으로는 natural media synthesis가 아니라는 점을 분명히 두는 것이 좋습니다. GPU는 “처음부터 무조건”이 아니라 **동시 브러시 수와 wet-media 요구가 커질 때** 도입하는 편이 구현 리스크 대비 효율이 좋습니다. citeturn6view3turn24view0turn40view1turn39view0turn25view0turn15view0

## 실용성이 높은 구현 계층

**연속 스트로크 엔진**

| 구분 | 내용 | 근거 |
|---|---|---|
| 핵심 아이디어 | 입력 포인트를 일정 거리·시간 간격으로 재샘플링한 뒤 dab를 찍거나, 포인트 집합으로 외곽 폴리곤을 생성합니다. Krita Pixel/MyPaint 계열은 brush tip의 impression인 **dab**를 spacing에 따라 연속 배치하는 구조이고, perfect-freehand는 입력점을 spline point와 outline point로 변환합니다. | citeturn24view0turn40view1turn6view3 |
| 구현 전략 | `pointer events → low-pass/smoothing → resample → tangent/pressure/speed 계산 → dab stamp` 순서가 기본입니다. Processing에서는 미리보기 경로는 `curveVertex()`로 부드럽게 그릴 수 있지만, 실제 paint accumulation은 개별 dab 또는 삼각형/폴리곤 채움이 더 안정적입니다. | citeturn10view0turn6view11turn35view0 |
| 성능 최적화 기법 | MyPaint는 한 motion update에서 발생한 dab들을 **먼저 큐에 모은 뒤**, 나중에 tile fetch/update를 한 번에 수행하도록 바꿔 성능을 높였습니다. 또한 tile 단위 병렬 처리와 벡터화를 사용했습니다. | citeturn25view0 |
| 장점 | 가장 구현 난도가 낮고, pressure·speed·texture·smudge로 확장이 쉽습니다. libmypaint/Hokusai/qtmypaint 같은 실전 사례가 많아 참조하기 좋습니다. | citeturn6view1turn9view3turn35view0 |
| 단점 | texture·jitter·smudge가 없으면 “원형 도장 반복”처럼 보이기 쉽습니다. 긴 스트로크에서 dab 반복성이 드러날 수 있습니다. | citeturn24view0turn22view0 |
| 관련 오픈소스·라이브러리 | **최우선:** libmypaint(ISC), Hokusai(MIT/Apache-2.0), qtmypaint(BSD-3-Clause), perfect-freehand(MIT). perfect-freehand는 Processing 직접 포팅 난도가 낮고, libmypaint/Hokusai는 구조 참조 가치가 큽니다. | citeturn6view1turn9view3turn35view0turn20view1 |
| 참고 논문·기사 | **최우선:** JCGT의 선형 브러시 스트로크 렌더링, MyPaint brush engine/backend 문서, MyPaint 성능 개선 글. | citeturn15view0turn10view0turn25view0 |

**자연스러운 유기성 레이어**

| 구분 | 내용 | 근거 |
|---|---|---|
| 핵심 아이디어 | 자연스러움은 `elliptical dabs + direction filter + random/speed offset + tracking noise + texture + scatter + tilt/rotation`의 조합에서 나옵니다. 한 요소만 키우면 인공적으로 보이기 쉽고, 저주파 변동과 고주파 난조를 분리해서 넣는 편이 자연스럽습니다. | citeturn12view0turn40view1turn9view0turn38search0turn39view0 |
| 구현 전략 | Processing에서는 `noise()`로 radius, opacity, hue drift, texture phase를 만들고, MyPaint식 `elliptical dab angle/ratio`, `direction filter`, `offset by random`, `offset by speed`를 brush state에 넣습니다. Bristle 감은 Krita Bristle의 density/random offset/shear를 2D로 단순화해 흉내 내는 것이 실용적입니다. | citeturn6view12turn12view0turn40view1turn39view0 |
| 성능 최적화 기법 | 노이즈는 매 dab마다 새로 생성하지 말고 pre-baked noise texture 또는 2D/3D noise field를 재사용하는 편이 유리합니다. 복잡한 brush tip은 느려질 수 있으므로, Krita Bristle 문서가 말하듯 brush tip shape 복잡도와 bristle 수를 함께 낮춰야 합니다. | citeturn39view0turn13view3 |
| 장점 | 동일한 stroke model 위에 덧입히기 쉬워서 구현 대비 체감 품질 향상이 큽니다. 특히 tilt·angle·ratio만으로도 calligraphic 혹은 flat-brush 느낌이 빠르게 생깁니다. | citeturn12view0turn9view0 |
| 단점 | random/jitter를 직접 난수로만 넣으면 “떨림”으로 보일 수 있습니다. Rough.js식 roughness와 bowing은 스케치·화이트보드에는 적합하지만, 젖은 붓이나 유화 붓 결을 대체하지는 못합니다. | citeturn22view0 |
| 관련 오픈소스·라이브러리 | **최우선:** Krita MyPaint/Bristle/Color Smudge 문서. **보조:** Hokusai의 `tracking_noise`, tilt, smudge port. **저우선순위:** Rough.js는 “손그림 같은 불완전성”을 주는 아이디어 뱅크로만 사용. | citeturn39view0turn38search0turn9view0turn22view0 |
| 참고 논문·기사 | **실전 문서 우선:** MyPaint/Krita 공식 문서. 논문보다는 엔진 문서가 바로 코드에 반영하기 쉽습니다. | citeturn12view0turn39view0turn38search0 |

**점점 얇아지고 옅어지는 모델**

| 구분 | 내용 | 근거 |
|---|---|---|
| 핵심 아이디어 | `pressure → diameter/opacity`, `velocity → radius/opacity/offset`, `stroke progress/time → taper/depletion`, `supply → saturation/value loss`를 함께 써야 합니다. pressure만 size에 연결하면 “태블릿 데모”처럼 보이고, 시간 기반 고갈이 있어야 붓맛이 납니다. | citeturn40view2turn40view0turn39view0turn20view3 |
| 구현 전략 | MyPaint는 pressure, fine/gross speed, custom input, stroke duration/hold time/threshold를 제공합니다. Krita Bristle은 Ink Depletion으로 drawing time에 따라 opacity와 saturation을 줄이고, Soak Ink로 다른 색을 받아옵니다. perfect-freehand는 real pressure가 없을 때 velocity 기반 `simulatePressure`와 taper 옵션을 씁니다. | citeturn40view0turn40view1turn39view0turn20view3turn20view4 |
| 성능 최적화 기법 | velocity는 MyPaint backend가 설명하는 1차 저역통과 필터처럼 smoothing한 뒤 사용하고, 매핑 곡선은 런타임 함수 호출 대신 LUT로 캐시하는 편이 좋습니다. 또한 opacity linearization처럼 dab overlap 보정이 있어야 spacing 변화에도 stroke response가 덜 흔들립니다. | citeturn10view0turn40view1turn9view0 |
| 장점 | 질문의 조건인 “시간·속도·압력에 따라 점점 얇아지고 옅어짐”을 가장 직접적으로 만족시킵니다. 텍스처가 평범해도 taper와 depletion만으로 상당히 그럴듯해집니다. | citeturn39view0turn20view4 |
| 단점 | 실제 태블릿 pressure가 없으면 한계가 있습니다. perfect-freehand처럼 distance 기반 pressure 추정은 좋지만, 붓이 종이를 머금고 마르는 느낌까지는 자동으로 생기지 않습니다. | citeturn20view3turn39view0 |
| 관련 오픈소스·라이브러리 | **최우선:** Krita Bristle, MyPaint Brush Engine, perfect-freehand. **보조:** JPen 또는 Processing Tablet 라이브러리로 pressure/tilt 입력 확보. | citeturn39view0turn12view0turn20view3turn14view0turn41view0 |
| 참고 논문·기사 | **실전 우선:** MyPaint/Krita 공식 문서. **보조:** pressure-sensitive freehand 구현 사례로 perfect-freehand README. | citeturn12view0turn39view0turn6view3 |

## 고급 시뮬레이션 계층

**측정·데이터 기반 3D 붓**

| 구분 | 내용 | 근거 |
|---|---|---|
| 핵심 아이디어 | Project Gustav의 *Simple Data-Driven Modeling of Brushes*는 실제 붓 변형을 측정해 작은 lookup table로 constrained brush state를 근사함으로써, 이전 물리 기반 방식보다 **한 자릿수(order-of-magnitude) 빠르면서** 변형 fidelity를 높였습니다. | citeturn37view0 |
| 구현 전략 | Processing/Java에서 풀 3D brush를 바로 구현하기보다는, 먼저 `tilt/pressure/attack angle → brush state index` 형태의 **2D LUT brush**로 축소해 적용하는 것이 현실적입니다. 즉, Gustav의 “측정 기반 deformation” 아이디어를 2D 파라미터화로 번역하는 편이 좋습니다. | citeturn37view0turn6view5 |
| 성능 최적화 기법 | 상태 전이를 연속 ODE로 풀지 않고 LUT 조회와 보간으로 처리하는 것이 요지입니다. 그래서 hero brush 한두 개에는 고급 모드로, 일반 브러시에는 간소화 모드로 분리하기 좋습니다. | citeturn37view0 |
| 장점 | “물리감 있는 붓 변형”을 가장 싸게 얻는 중간 해법입니다. Wetbrush보다 부담이 낮고, 단순 2D dab보다 붓의 탄성/기울기 감이 좋습니다. | citeturn37view0turn6view6 |
| 단점 | 공개된 drop-in Java/Processing 라이브러리가 없습니다. 논문 개념을 직접 재설계해야 합니다. | citeturn37view0turn27search1 |
| 관련 오픈소스·라이브러리 | 직접 대응 OSS는 약하지만, Hokusai/libmypaint의 state machine과 결합하기 좋은 상위 아이디어입니다. | citeturn9view0turn9view3 |
| 참고 논문·기사 | **최우선:** Microsoft Research의 *Simple Data-Driven Modeling of Brushes*. | citeturn37view0 |

**픽업 맵 기반 세부 보존 도색**

| 구분 | 내용 | 근거 |
|---|---|---|
| 핵심 아이디어 | *Detail-Preserving Paint Modeling for 3D Brushes*는 반복적인 brush–canvas paint exchange와 직접적인 3D brush surface mapping이 색 디테일 손실과 비효율을 만든다고 보고, 이를 해결하기 위해 **canvas snapshot buffer**와 **2D resolution-matched pickup map**을 제안했습니다. | citeturn27search0turn6view9 |
| 구현 전략 | Processing에서는 “현재 brush bbox 아래 캔버스 패치”를 한 번 복사해 local pickup buffer로 만들고, 그 패치에서만 smudge/pickup을 샘플한 뒤 결과를 합성하면 됩니다. 즉, full-canvas sampling이 아니라 **local ROI snapshot**으로 바꾸는 것입니다. | citeturn6view9turn6view10turn13view3 |
| 성능 최적화 기법 | stroke segment마다 snapshot을 한 번만 만들고, 이후 dab들은 그 snapshot에서 샘플합니다. dirty tile 기반과 결합하면 CPU/GPU 모두 locality가 좋아집니다. | citeturn6view9turn25view0turn9view3 |
| 장점 | full wet simulation으로 가지 않으면서도 색 streak와 brush pickup 품질을 크게 끌어올릴 수 있습니다. Color Smudge보다 한 단계 더 정교한 중간 해법입니다. | citeturn6view9turn38search0 |
| 단점 | dab 엔진만 쓸 때보다 상태 관리가 복잡해집니다. ROI copy, snapshot invalidation, brush-local cache를 설계해야 합니다. | citeturn6view9turn13view3 |
| 관련 오픈소스·라이브러리 | 직접 구현체는 공개되지 않았지만, qtmypaint의 tile event 구조와 Hokusai의 tiled surface가 이를 옮기기 좋은 발판입니다. | citeturn35view0turn9view3turn8view0 |
| 참고 논문·기사 | **최우선:** Microsoft Research의 *Detail-Preserving Paint Modeling for 3D Brushes*. | citeturn27search0turn6view9 |

**젖은 붓·흡수지 시뮬레이션**

| 구분 | 내용 | 근거 |
|---|---|---|
| 핵심 아이디어 | Wetbrush는 brush, paint, canvas의 상호작용을 **bristle level**에서 GPU로 실시간 시뮬레이션합니다. MoXi는 흡수지에서의 ink dispersion을 lattice Boltzmann 기반 porous flow로 모델링했고, 고전적 watercolor 연구는 translucent glaze, shallow-water simulation, Kubelka–Munk compositing을 사용했습니다. 중국 붓 연구는 pore resistance와 tuft deformation까지 모델링했습니다. | citeturn6view6turn30search0turn6view8turn15view3turn15view4 |
| 구현 전략 | Processing에서 이 전부를 그대로 구현하려 하기보다, 먼저 **국소 시뮬레이션 창**과 **저해상도 state texture**로 축소하는 편이 좋습니다. 실무적으로는 Krita Color Smudge의 spacing/smudge/pain thickness/overlay를 surrogate로 쓰고, 필요한 경우에만 별도의 wet-pass shader를 추가하는 방식을 권합니다. | citeturn38search0turn13view3turn6view6 |
| 성능 최적화 기법 | full-canvas 유체 대신 brush bbox ROI만 ping-pong 처리하고, diffusion/drying은 저해상도 상태 텍스처에서 계산한 뒤 업샘플하는 편이 현실적입니다. Wetbrush 자체가 GPU를 전제로 한 이유도 이 계산량 때문입니다. | citeturn6view6turn13view0turn13view3 |
| 장점 | 가장 설득력 있는 wet media 결과를 얻을 수 있습니다. 수묵, 수채, impasto oil을 분리된 재질로 다룰 수 있습니다. | citeturn6view6turn30search0turn6view8 |
| 단점 | Processing/Java 단독으로는 구현 비용이 큽니다. 물리 정확도와 60FPS를 동시에 유지하려면 GPU/네이티브 확장이 사실상 필요합니다. | citeturn6view6turn37view0 |
| 관련 오픈소스·라이브러리 | 직접적인 공개 엔진은 제한적입니다. 따라서 이 계층은 참고 논문 기반 R&D로 보고, 실전 엔진은 libmypaint/Krita/Hokusai 계열로 유지하는 편이 안전합니다. | citeturn6view1turn9view3turn38search0 |
| 참고 논문·기사 | **최우선:** Wetbrush, MoXi, Computer-Generated Watercolor, Real-Time Painting with an Expressive Virtual Chinese Brush, Advanced Design for a Realistic Virtual Brush. | citeturn6view6turn30search0turn6view8turn15view3turn15view4 |

## Processing Java 구현 패턴

실용적인 Processing/Java 아키텍처는 **입력 샘플러와 브러시 상태 계산을 CPU에서 하고, dab 합성과 후처리를 타일·오프스크린·셰이더로 분리**하는 구조입니다. 이 그림은 MyPaint의 velocity filtering·tile compositing, qtmypaint의 `startStroke()/strokeTo()`와 tile update signal, Hokusai의 tile-backed canvas, 그리고 Processing의 `PGraphics`/`PShader` 제약을 반영해 정리한 것입니다. citeturn10view0turn35view0turn8view0turn9view3turn6view10turn13view0

```mermaid
flowchart LR
    A[태블릿 또는 마우스 이벤트] --> B[거리 기반 재샘플링]
    B --> C[브러시 상태 필터링]
    C --> D[pressure speed time tilt stroke progress 계산]
    D --> E{렌더 경로}
    E --> F[CPU dab 생성기]
    E --> G[GPU shader pass]
    F --> H[dirty tile 큐]
    H --> I[worker thread 합성]
    G --> J[ping pong PGraphics]
    I --> K[오프스크린 캔버스]
    J --> K
    K --> L[최종 화면 합성]
```

아래 의사코드는 가장 권장되는 **CPU 우선 구현**입니다. 핵심은 `spacing`을 brush radius나 실제 draw size에서 계산하고, 한 번의 입력 업데이트에서 나온 dab들을 즉시 캔버스에 쓰지 말고 **tile batch로 모아 flush**하는 점입니다. 이는 MyPaint의 deferred tile access와 qtmypaint의 tile update 구조를 Processing 쪽으로 번역한 형태입니다. citeturn25view0turn35view0turn40view1

```java
// Processing(Java mode) 스타일 의사코드
class BrushState {
  float x, y;
  float pressure;
  float speed;
  float strokeProgress;
  float tiltX, tiltY;
  float diameter;
  float opacity;
  float angle;
  float ink;       // 1.0 -> full, 0.0 -> empty
  float wetness;   // 1.0 -> wet, 0.0 -> dry
}

PGraphics canvas;          // 최종 누적 버퍼
TileCache tiles;           // 64x64 또는 128x128 dirty tile
ArrayList<Sample> rawPts = new ArrayList<>();
ArrayList<Dab> pendingDabs = new ArrayList<>();
BrushState state = new BrushState();

void setup() {
  size(1920, 1080, P2D);                 // shader를 위해 P2D/P3D 사용
  canvas = createGraphics(width, height, P2D);
  tiles  = new TileCache(64, 64);
}

void onPointerEvent(float x, float y, float p, float tx, float ty, float tSec) {
  rawPts.add(new Sample(x, y, p, tx, ty, tSec));
}

void updateStroke() {
  ArrayList<Sample> resampled = Resampler.byDistance(rawPts, spacingFor(state));
  for (Sample s : resampled) {
    state.speed = Filters.lowPassSpeed(s);           // MyPaint식 속도 필터
    state.strokeProgress = StrokeModel.update(s);    // duration / hold time
    state.pressure = s.pressure;

    state.diameter = mapDiameter(state.pressure, state.speed, state.strokeProgress, state.ink);
    state.opacity  = mapOpacity(state.pressure, state.speed, state.strokeProgress, state.ink);
    state.angle    = computeAngleFromTiltAndDirection(s, state);

    Dab dab = Dab.fromSample(s, state);
    pendingDabs.add(dab);

    state.ink = max(0, state.ink - depletionRate(state));   // 잉크 고갈
    state.wetness *= 0.995;                                  // 간단 건조 모델
  }
}

void flushDabs() {
  HashSet<Tile> dirty = tiles.collectTouchedTiles(pendingDabs);
  // 실전에서는 tile별 worker thread 배정
  for (Tile tile : dirty) {
    tile.begin();
    for (Dab dab : pendingDabs) {
      if (!tile.intersects(dab.bounds)) continue;
      dab.stamp(tile.pg);   // brush mask + texture + smudge/pickup
    }
    tile.end();
  }
  pendingDabs.clear();
}

void draw() {
  updateStroke();
  flushDabs();
  image(tiles.composeTo(canvas), 0, 0);
}
```

브러시가 많아지거나 smudge/drying을 넣기 시작하면, 국소 ROI에 대해 `PShader`를 쓰는 편이 낫습니다. Processing의 `PShader`는 `P2D/P3D`에서만 동작하고, uniform과 texture를 계속 갱신할 수 있으므로 `stateTex / brushTex / noiseTex`를 ping-pong하는 구조가 잘 맞습니다. `shader()`와 `set()`은 그 용도로 충분한 API를 제공합니다. citeturn13view0turn13view1turn13view2turn13view3

```java
PGraphics front, back;
PShader brushPass;

void setupGPU() {
  front = createGraphics(width, height, P2D);
  back  = createGraphics(width, height, P2D);
  brushPass = loadShader("brushFrag.glsl");
}

void runBrushShader(PImage brushMask, PImage noiseTex, BrushState s) {
  brushPass.set("uCanvasTex", front);
  brushPass.set("uBrushTex", brushMask);
  brushPass.set("uNoiseTex", noiseTex);
  brushPass.set("uCenter", s.x, s.y);
  brushPass.set("uDiameter", s.diameter);
  brushPass.set("uOpacity", s.opacity);
  brushPass.set("uAngle", s.angle);
  brushPass.set("uInk", s.ink);
  brushPass.set("uWetness", s.wetness);

  back.beginDraw();
  back.shader(brushPass);
  back.image(front, 0, 0);
  back.endDraw();

  PGraphics tmp = front;
  front = back;
  back = tmp;
}
```

## 성능 목표와 최적화 전략

아래 차트는 특정 하드웨어 실측이 아니라, 공개 자료가 설명한 엔진 구조와 계산 복잡도를 바탕으로 정리한 **상대 실시간성 지수**입니다. 의미는 간단합니다. **무배치 CPU stamping**은 가장 빨리 한계에 도달하고, **배치+타일+스레드**는 확실한 개선을 주며, **GPU 세그먼트/셰이더**는 대량 생성에 가장 유리합니다. 반면 **bristle-fluid**는 품질은 높지만 같은 프레임 예산에서 처리량을 많이 잡아먹습니다. MyPaint의 deferred tiles/OpenMP/SSE, Krita의 multithreaded brush tips, JCGT의 GPU single draw call, Wetbrush의 GPU 중심 구조가 이 해석의 근거입니다. citeturn25view0turn24view0turn15view0turn6view6

```mermaid
xychart-beta
    title "상대 실시간성 비교"
    x-axis ["CPU 무배치", "CPU 배치+타일", "GPU 세그먼트", "GPU 브리슬 유체"]
    y-axis "상대 지수" 0 --> 100
    bar [25, 60, 90, 45]
```

1920×1080에서 60FPS를 목표로 할 때의 **권장 기법 선택 기준**은 아래처럼 잡는 것이 안전합니다. 이 수치는 “이 정도 동시 브러시 규모라면 어떤 구조를 우선 채택할 것인가”를 뜻하는 설계 가이드이며, 특정 PC에서의 벤치마크 보장이 아닙니다. citeturn25view0turn15view0turn13view0turn6view10turn39view0turn38search0

| 목표 장면 | 권장 구조 | 넣어도 되는 효과 | 피해야 할 것 |
|---|---|---|---|
| **동시 브러시 1–2개** | CPU dab 엔진 + dirty tile + offscreen `PGraphics` | pressure/speed, elliptical dab, light texture, 간단 smudge, taper. citeturn40view1turn6view10turn39view0 | full-canvas wet diffusion. citeturn6view6turn30search0 |
| **동시 브러시 4–8개** | CPU batched tiles + worker thread + finished stroke bake | bristle random offset, ink depletion, local pickup buffer, scatter 제한. citeturn25view0turn39view0turn6view9 | 고해상도 복잡 brush tip, 무한 smudge resampling. citeturn39view0turn38search0 |
| **동시 브러시 8–16개** | GPU shader pass + tile compositing + background flattening | noise texture, opacity/dry LUT, local ROI smudge/dry. citeturn13view3turn15view0 | 모든 active stroke에 CPU 개별 sampling. citeturn15view0turn25view0 |
| **동시 브러시 16개 이상 또는 wet-paper 모드** | GPU 필수. active ROI만 동적 시뮬레이션, completed stroke는 고정 버퍼로 bake | 저해상도 state texture, 비동기 확산, 고급 브러시는 선택적 적용. citeturn6view6turn30search0turn6view8 | full-resolution bristle-fluid를 모든 stroke에 상시 적용. citeturn6view6 |

실전 최적화에서 특히 중요한 것은 다음 네 가지입니다. 첫째, **stroke 진행 중인 부분만 동적으로 계산하고 완성된 결과는 bake**합니다. 둘째, **tile dirty rect**를 유지해 화면 전체를 재합성하지 않습니다. 셋째, **brush state 계산은 샘플(point) 수에 대해 수행하고 픽셀마다 하지 않습니다**. 넷째, shader를 쓰더라도 전체 캔버스가 아니라 **brush ROI**만 ping-pong합니다. 이 네 가지는 각각 MyPaint/Hokusai/qtmypaint/JCGT/Wetbrush의 구조를 보면 거의 공통적으로 드러나는 패턴입니다. citeturn25view0turn9view3turn35view0turn15view0turn6view6

## 권장 구현 순서와 참고 소스

먼저, 바로 적용 가능한 오픈소스·라이브러리·문서의 우선순위를 정리하면 아래와 같습니다. 가능한 한 **공식/1차 자료**와 **한국어 문서가 있는 경우 그 문서**를 우선 배치했습니다. citeturn6view1turn9view3turn35view0turn20view1turn22view0turn14view0turn41view0

| 우선순위 | 프로젝트 | 유형 | 언어 | 라이선스 | 추천 용도 | 활용 예시 | 근거 |
|---|---|---|---|---|---|---|---|
| 최고 | libmypaint | 브러시 엔진 라이브러리 | C/C++ | ISC | MyPaint식 dab/state/settings 구조의 기준점 | MyPaint와 다른 프로그램에서 사용되는 brush library. citeturn6view1turn34view0 | citeturn6view1turn33search1turn34view0 |
| 최고 | Hokusai | libmypaint 호환 엔진 | Rust | MIT 또는 Apache-2.0 | tile-backed infinite canvas, modern port 구조 참조 | live demo와 examples, tile-backed canvas. citeturn9view3turn8view0 | citeturn9view3turn8view0 |
| 최고 | qtmypaint | libmypaint 통합 예제 | C/C++/Qt | BSD-3-Clause | tile surface, `startStroke()/strokeTo()` API, pressure/tilt 흐름 참조 | demo와 tile update signal 기반 UI 결합. citeturn35view0 | citeturn35view0 |
| 최고 | Krita 공식 문서 | 엔진 레퍼런스 | 문서 | GFDL 계열 문서 라이선스 | Pixel/MyPaint/Bristle/Color Smudge 파라미터 설계 | 한국어 문서로 spacing, smudge, depletion, bristle density를 바로 확인 가능. citeturn24view0turn12view0turn39view0turn38search0 | citeturn24view0turn12view0turn39view0turn38search0 |
| 높음 | perfect-freehand | freehand outline 생성 | TypeScript | MIT | spline + outline + taper + pressure 시뮬레이션 | repo example과 demo가 명확함. citeturn20view0turn20view2 | citeturn20view0turn20view2turn20view3 |
| 높음 | Processing docs | 렌더링 API | Java/GLSL 문서 | CC BY-NC-SA 문서 라이선스 | `PGraphics`, `PShader`, `shader()`, `noise()`, `curveVertex()` | Processing native pattern에 바로 대응. citeturn6view10turn13view0turn13view1turn6view12turn6view11 | citeturn6view10turn13view0turn13view1turn13view2turn13view3turn6view12turn6view11 |
| 중간 | codeanticode/tablet | Processing 태블릿 입력 | Java | LGPL 계열 표기 | Processing에서 pressure/tilt 입력을 빨리 붙일 때 | Wacom 위주, 저장소는 2024년에 archived 상태. | citeturn14view0turn32search5 |
| 중간 | JPen | Java 펜 입력 라이브러리 | Java/JNI/C | LGPL | Java 환경 전반의 pressure/tilt 입력 | Maven Central 패키지와 JNI/Wintab provider 기반. | citeturn41view0turn14view1 |
| 낮음 | Rough.js | sketch/hand-drawn 스타일 | TypeScript/JS | MIT | roughness, bowing, hachure 등 불완전성 아이디어 | Canvas/SVG examples 다수. natural media 엔진이 아닌 보조 아이디어로 적합. | citeturn22view0 |

마지막으로, 구현 순서는 아래 체크리스트처럼 잡는 것이 가장 안전합니다. 이 순서는 **최소 기능 제품을 빨리 만들고, 그 뒤에 자연스러움과 성능, 마지막에 고급 시뮬레이션을 쌓는 순서**입니다. citeturn24view0turn40view1turn39view0turn25view0turn15view0turn6view6

- [ ] `P2D` 기반 sketch와 `createGraphics()` 오프스크린 캔버스를 먼저 만든다. stroke 결과는 즉시 화면에 직접 그리지 말고 버퍼에 누적한다. citeturn6view10turn13view0
- [ ] 입력 이벤트를 **거리 기반 재샘플링**하고, 기본 dab spacing을 `actual radius` 기준으로 잡는다. 미리보기 spline이 필요하면 `curveVertex()`를 추가하되, 실제 채색은 dab 또는 outline fill로 나눈다. citeturn40view1turn6view11turn6view3
- [ ] pressure·speed·stroke progress를 받아 `diameter`, `opacity`, `angle`을 매핑한다. 실제 pressure가 없으면 perfect-freehand식 simulatePressure 또는 속도 기반 가짜 pressure를 쓴다. citeturn20view3turn40view0turn40view2
- [ ] elliptical dab, direction filter, random offset, Perlin noise texture를 넣어 “도장 반복”을 먼저 깨뜨린다. citeturn12view0turn9view0turn6view12
- [ ] dirty tile 큐와 batched flush를 넣고, 완료된 stroke는 배경 버퍼로 bake한다. 브러시가 늘어나기 전에는 이 단계가 GPU보다 우선이다. citeturn25view0turn35view0turn9view3
- [ ] 그 다음에 smudge pickup, local snapshot buffer, bristle random offset, ink depletion, soak ink를 추가한다. 이 단계에서 이미 대부분의 “자연스러운 붓맛”이 나온다. citeturn6view9turn38search0turn39view0
- [ ] 동시 브러시 수가 커지면 `PShader`로 ROI 기반 smudge/dry/texture pass를 분리한다. `set(name, tex)`로 state texture와 noise texture를 넘기고 ping-pong한다. citeturn13view1turn13view3
- [ ] 마지막으로만 Gustav/Wetbrush/MoXi/watercolor 계열의 고급 모드를 실험한다. 이들은 전역 기본 모드가 아니라 **selective high-quality mode**로 설계하는 편이 현실적이다. citeturn37view0turn6view6turn30search0turn6view8

실무적으로 가장 추천하는 최종 스택은 다음과 같습니다. **Processing `P2D` + 오프스크린 `PGraphics` + libmypaint/Krita 스타일의 거리 재샘플링 dab 엔진 + MyPaint식 sensor mapping + Krita Bristle/Color Smudge식 depletion/pickup + 필요 시 `PShader` ROI pass**입니다. 이 조합이 질문의 네 조건—연속성, 자연스러움, 점진적 얇아짐·옅어짐, 다량 생성 성능—을 가장 균형 있게 만족합니다. 반대로 Wetbrush/MoXi 급 물리 시뮬레이션은 “기본 엔진”이라기보다, 잘 동작하는 dab 엔진 위에 얹는 **고급 연구 모드**로 보는 편이 맞습니다. citeturn24view0turn12view0turn39view0turn38search0turn25view0turn15view0turn6view6turn30search0