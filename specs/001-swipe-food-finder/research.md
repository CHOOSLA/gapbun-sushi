# Phase 0 Research: 갑분스시 (001-swipe-food-finder)

**Date**: 2026-12-09  
**Feature**: [spec.md](./spec.md)

## 1. Full-Stack Separation: Vite + React (Frontend) & Spring Boot 3 (Backend)

- **Decision**: 단일 저장소(`gapbun-sushi`) 내 `frontend/` (Vite + React 19 + TypeScript SPA/PWA)와 `backend/` (Spring Boot 3.5 / Java 17+ / Gradle) 분리 아키텍처 채택.
- **Rationale**:
  - **외부 API 지연을 사용자 대기 경로에서 분리**: Serverless 함수는 콜드 스타트가 발생하고 인메모리 캐시가 휘발되지만, 상시 구동되는 Spring Boot 서버는 도쿄 식당 메타데이터와 요일별 영업시간표를 Caffeine 로컬 인메모리 캐시와 PostgreSQL에 상주시켜 20ms 이내에 후보 덱을 응답할 수 있다.
  - **프론트엔드 경량화**: API 키 은닉, 공간 인덱싱, 데이터 정규화를 Spring Boot가 전담하므로 프론트엔드는 무거운 SSR 프레임워크 대신 순수 Vite + React 정적 번들(PWA)로 구성하여 초기 로딩 속도와 60fps 터치 스와이프 물리 연산에 집중한다.
  - **단일 레포 통합 관리**: Spec Kit 명세(`specs/001-swipe-food-finder/`)를 기준으로 프론트엔드와 백엔드의 API 계약을 한 저장소에서 원자적으로 검증한다.
- **Alternatives considered**:
  - *Next.js Serverless 단독 프록시*: 도쿄 로밍 환경에서 매 요청과 카테고리 전환마다 브라우저, Serverless 함수, Google Places API 간 왕복 지연(1.5~4초)이 발생할 수 있어 기각.
  - *프론트엔드와 백엔드 별도 Git 저장소 분리*: MVP 단계에서 스펙(`contracts/`)과 DTO 동기화 비용이 커지므로 단일 저장소 내 멀티 디렉터리 구조 선택.

---

## 2. 3-Tier Spatial Read-Through Cache & Local Opening-Hours Engine

- **Decision**: Caffeine 인메모리 스냅샷 캐시(Tier 1) -> PostgreSQL B-Tree 바운딩 박스 + Haversine(Tier 2) -> Google Places API v1 Read-Through 및 주요 거점 시드(Tier 3) + `Asia/Tokyo` 로컬 영업시간 실시간 판별 엔진 적용.
- **Rationale**:
  - 식당의 위치, 상호명, 사진, 평점, 주간 정기 영업시간표(`regularOpeningHours.periods`, 브레이크 타임 분리 구간 포함)는 분 단위로 변하지 않는다.
  - 매 요청마다 외부 Google API에 영업 여부를 질의하는 대신, 수집 시점에 주간 영업 구간(`openDay`, `openHour`, `openMinute`, `closeDay`, `closeHour`, `closeMinute`)을 DB에 함께 저장한다.
  - 요청 시점에는 Spring Boot의 `TokyoOpeningHoursEvaluator`가 `ZonedDateTime.now(ZoneId.of("Asia/Tokyo"))`를 기준으로 메모리 상에서 1ms 미만에 현재 영업 중 여부(`isOpenNow`)와 40분 이내 마감 여부(`isClosingSoon`)를 실시간 재계산한다. 캐시된 데이터를 사용해도 브레이크 타임 진입이나 마감 임박 배지가 요청 시점 기준으로 정확히 반영된다.
  - 또한 Caffeine에 JSON 역직렬화가 완료된 불변 레코드(`CachedRestaurantRecord`)를 직접 보관하고 캐시 히트 경로에서는 `@Transactional` DB 커넥션 획득을 생략하여 핫 캐시 응답 시간을 수 밀리초 수준으로 유지한다.
  - **공간 쿼리 단순화**: PostGIS 네이티브 확장 의존성 없이 일반 PostgreSQL의 `(lat, lng)` 복합 B-Tree 인덱스로 사각 바운딩 박스를 1차 조회한 뒤 Java에서 정밀 Haversine 원형 거리(m)로 2차 필터링하여 인프라 복잡도를 낮추고 H2 테스트 호환성을 확보한다.
- **Alternatives considered**:
  - *PostGIS + Redis GEO 풀 인프라*: 도쿄 핵심 식당 수천~수만 건 규모에서는 애플리케이션과 Redis 사이의 네트워크 홉조차 없는 Caffeine 인메모리 캐시 + PostgreSQL B-Tree 조합이 더 빠르고 운영 컨테이너 수를 절반으로 줄일 수 있어 기각.

---

## 3. Google Places API (New) Upstream Sync Strategy (Cache Miss 시)

- **Decision**: `places:searchNearby` (`all`과 장소 타입만으로 구분되는 `western`, `asian`, `cafe`)와 `places:searchText` (`ramen`, `sushi`, `tonkatsu` 등 세부 일본어 장르) 하이브리드 수집기(`GooglePlacesClient`, Spring `RestClient` 기반) 채택.
- **Rationale**:
  - `places:searchNearby`는 원형 반경 내 식당 전반을 조회하는 데 적합하고, `places:searchText`는 Table A 기본 타입에 없는 일본 세부 외식 장르(`とんかつ`, `定食 丼`, `居酒屋 焼き鳥`)를 사각 바운딩 박스(`locationRestriction.rectangle`) 안에서 수집하는 데 적합하다.
  - 수집 시 `X-Goog-FieldMask`에 `places.regularOpeningHours`와 `places.currentOpeningHours`를 함께 포함하여 이후 캐시 및 DB 히트 시 로컬 영업시간 엔진이 동작하도록 한다.
  - `regularOpeningHours`는 특별 영업시간을 담지 않는다고 공식 문서에 명시되어 있어 임시 휴무를 알 수 없다. 요청일 0시부터 7일치 실제 영업시간인 `currentOpeningHours`를 먼저 적용하고, 그 7일이 끝나는 시각에 맞춰 수집 기록도 만료시킨다. `businessStatus`로 휴업과 폐업도 제외한다.
  - `searchText`에 `openNow: true`를 넣지 않는다. 수집 결과를 최대 7일간 재사용하므로, 넣으면 수집할 때 닫혀 있던 식당이 그 기간 내내 빠진다. 대신 카드가 모자라면 다음 구역을 이어서 수집한다(Section 7). 한 번에 받을 쪽수는 `app.places.text-search-max-pages`로 조정하며(기본 1쪽 20곳) API 상한은 3쪽 60곳이다.
  - Place 리소스에는 현지어 상호명을 따로 주는 필드가 없다. 같은 검색을 `languageCode: ja`로 한 번 더 보내되 `id`와 `displayName`만 요청하고, 한국어 검색과 동시에 실행해 응답 지연을 늘리지 않는다. 이 검색이 실패해도 식당 목록은 한국어 이름으로 응답한다. `searchText`는 언어에 따라 순위가 조금 달라, 실제 조회에서 20곳 가운데 2곳이 일본어 이름 없이 왔다(`searchNearby`는 20곳 모두 일치). 다른 구역이나 다시 수집할 때 이름이 오면 채운다.
  - `displayName`은 `languageCode: ko`로 요청해도 한국어, 영어, 일본어가 섞여 온다(실제 `hotpot` 조회 20곳은 각각 8곳, 6곳, 6곳). 이름으로 카테고리를 정할 때는 표시용 이름에 단서가 없으면 일본어 이름을 본다.
  - `GOOGLE_PLACES_API_KEY`가 설정되지 않은 로컬 개발 환경에서는 도쿄와 후쿠오카 거점 시드 데이터를 자동 적재하여 과금 없이 동일한 API 계약을 검증한다. 백엔드 테스트는 키가 설정된 환경에서도 항상 이 시드 모드로 실행한다.
- **Alternatives considered**:
  - *`openNow: true`를 유지하고 수집 기록을 시간대별로 분리*: 시간대마다 다시 수집해야 하고, 같은 시간대 안에서 늦게 문을 여는 식당은 여전히 빠져 기각.
  - *확정한 식당만 Place Details로 일본어 이름 조회*: 호출 수는 더 적지만 확정 화면에서 로밍 왕복이 한 번 더 생기고 실패 처리가 화면까지 번져 기각.

---

## 4. Photo Proxy & Roaming Latency Optimization

- **Decision**: Spring Boot `/api/v1/photos` 엔드포인트 + Caffeine `photoUri` 캐시(TTL 24h) + `maxWidthPx=720` 제한 + 프론트엔드 다음 카드 선로딩(Preload).
- **Rationale**:
  - 클라이언트에 `GOOGLE_PLACES_API_KEY`를 노출하지 않으면서 이미지 로딩 지연을 줄이기 위해, Spring Boot가 최초 1회만 Google Places Photo Media(`skipHttpRedirect=true`, `maxWidthPx=720`)를 호출해 공개 CDN URL(`lh3.googleusercontent.com/...`)을 Caffeine에 24시간 캐싱하고 `302 Found`(`Cache-Control: public, max-age=86400`)로 리다이렉트한다.
  - 허용된 `places/{placeId}/photos/{photoId}` 정규식만 통과시켜 SSRF(Server-Side Request Forgery) 가능성을 차단한다.

---

## 5. Fast Coarse GPS & Editorial Minimal UI (Frontend)

- **Decision**: 기지국/Wi-Fi 캐시 우선 위치 획득(`maximumAge: 120000, enableHighAccuracy: false`) + `motion` 물리 드래그 + `zustand` 세션 스토어 + 에디토리얼 라이트 무채색 디자인 시스템.
- **Rationale**:
  - 도쿄 빌딩 밀집 구역에서 위성 고정밀 GPS만 대기하면 3~5초가 소요되므로 OS 캐시 위치를 먼저 획득해 초기 진입 지연을 줄인다.
  - 헌장 VI에 따라 이모지와 다크 네온 생성형 템플릿을 배제하고, 오프화이트 배경(`#FAF9F6`)과 잉크 블랙(`#18181B`) 타이포그래피, 고정폭 숫자(`tabular-nums`), 단색 선형 아이콘만으로 정보 위계를 명확히 전달한다.

---

## 6. Fukuoka Service Area

- **Decision**: 거점 목록을 도시별로 묶어 후쿠오카 6곳(텐진역, 다이묘, 이마이즈미, 야쿠인역, 나카스, 하카타역)을 추가하고, GPS 허용 범위에 후쿠오카 시내와 다자이후를 더한다. 후보 조회와 캐시 구조는 바꾸지 않는다.
- **Rationale**:
  - 백엔드는 좌표만으로 조회하므로 도시를 구분할 필요가 없다. 일본 전역이 같은 시간대라 영업시간 판별도 그대로 적용된다.
  - 텐진 일대는 식당이 밀집해 전체 검색 한 번(최대 20곳)으로는 일부만 수집된다. 가까운 거점을 여러 곳 두면 거점마다 수집한 식당이 DB에 쌓이고, 반경이 겹치는 이웃 거점의 덱에도 함께 나온다. 나머지 식당은 Section 7의 방식으로 이어서 수집한다.
  - 조회 한 번에 드는 외부 호출 수는 도쿄와 같고, 새 거점을 처음 열 때만 수집이 일어난다.
- **Alternatives considered**:
  - *도시를 먼저 고르는 탭*: 거점 선택까지 탭이 한 번 늘어 기각. 도시 제목으로 묶은 한 목록에서 바로 고른다.
  - *거점을 DB에서 관리*: 거점이 12곳이고 거의 바뀌지 않아 코드 상수로 유지.

---

## 7. Reaching Every Restaurant in the Radius

- **Decision**: 도보 반경을 위경도에 고정된 사각 구역으로 나누고, 남은 카드가 3장 이하일 때마다 가장 가까운 구역 하나를 이어서 수집한다. 결과가 잘린 구역은 넷으로 나눈다(`data-model.md` Section 1.5). 카드 25장 상한을 없애고, 카테고리 검색의 첫 조회를 2쪽에서 1쪽으로 줄인다.
- **Rationale**:
  - `searchNearby`는 한 번에 20곳까지만 돌려주고 다음 쪽이 없으며, `searchText`도 모두 합해 60곳이 상한이다. 범위를 나누지 않으면 인기순 앞자리 식당만 되풀이해 나온다.
  - OpenStreetMap에 등록된 텐진과 하카타 일대 음식점 1,096곳의 실제 위치에 가상의 평점과 리뷰 수를 얹어 모의 조회했다. 텐진역 800m 안에서 조건을 통과하는 약 170곳 가운데 첫 조회는 평균 9곳을 찾고, 구역을 5개 이어서 조회하면 44곳, 16개면 84곳을 찾는다.
  - 실제 Google로도 텐진역 800m의 첫 조회를 확인했다(2026-12-20 02:23, `all`과 `hotpot`, 검색 4회). 두 조회 모두 상한인 20곳을 돌려주었고 전부 평점과 리뷰 기준을 통과했다. 받은 영업시간으로 계산하면 `all` 첫 조회의 카드는 12시 30분에 14장에서 16장, 19시 30분에 16장에서 18장으로 모의 조회보다 많고, 새벽 2시 30분에는 2장에서 3장이다.
  - 첫 조회의 범위는 사용자가 고른 도보 반경에 맞춘다. 가장 넓은 1,200m로 맞추면 반경을 바꿀 때 호출을 아끼지만, 같은 모의 조회에서 첫 덱의 카드가 평균 9장에서 6장으로 줄고 반경 밖 식당이 20칸을 차지해 드문 카테고리도 한 번에 끝나지 않는다.
  - 같은 모의 조회에서 카테고리 검색은 1쪽씩 여러 구역을 보나 2쪽씩 보나 같은 호출 수로 찾는 식당 수가 비슷했다. 첫 조회의 호출이 절반이 되므로 1쪽을 택한다.
  - 한꺼번에 모두 수집하면 호출 비용이 사용자가 보지도 않을 카드에 쓰인다. 카드를 넘기는 만큼만 조회하면 비용이 실제 사용량을 따라간다(헌장 IV). 새 식당이 없던 구역 다음부터는 사용자가 직접 요청할 때만 조회해, 드문 카테고리의 덱 끝에서 호출이 낭비되지 않게 한다.
  - `depth`는 원하는 구역 수를 나타내므로 로밍 환경에서 응답을 받지 못해 같은 요청을 다시 보내도 호출이 늘지 않는다.
  - 카드가 25장을 넘으면 응답이 커지므로 서버에서 gzip으로 압축한다.
- **Alternatives considered**:
  - *첫 조회에서 모든 구역 수집*: 텐진역 한 곳에 수십에서 수백 번의 호출이 필요해 기각.
  - *`rankPreference: DISTANCE`로 가까운 순 20곳씩 조회*: 다음 쪽이 없어 21번째 식당부터는 닿을 방법이 없어 기각.
  - *카테고리마다 나눠 전체 덱 채우기*: 카테고리 하나에도 20곳이 넘게 몰리는 상권에서는 여전히 빠지는 식당이 생겨 기각. 카테고리 조회에서 모인 식당은 전체 덱에도 함께 나온다.
  - *카페를 전체 덱에 포함*: 커피 체인과 제과점이 리뷰 수로 앞자리를 차지해 식사할 곳을 고르는 시간을 늘리므로 별도 카테고리로 둔다.
