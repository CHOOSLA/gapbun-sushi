# Data Model: 갑분스시 (001-swipe-food-finder)

**Date**: 2026-12-09  
**Spec**: [spec.md](./spec.md) | **Research**: [research.md](./research.md)

## 1. Backend Persistence Model (PostgreSQL + JPA)

### 1.1 `restaurants` Table (`RestaurantEntity`)

외부 Google Places API로부터 수집 및 정규화된 도쿄 식당 마스터 테이블이다. `(lat, lng)` 복합 인덱스를 통해 반경 바운딩 박스 조회를 수 밀리초 내에 처리한다.

| Column | PostgreSQL Type | Nullable | Description |
|--------|-----------------|----------|-------------|
| `place_id` (PK) | `VARCHAR(128)` | No | Google Place ID (`ChIJ...`) |
| `name_ko` | `VARCHAR(200)` | No | 한국어 또는 표시용 상호명 |
| `name_local` | `VARCHAR(200)` | No | 일본어 현지 원본 상호명 (확정 화면 병기용, FR-012) |
| `category` | `VARCHAR(32)` | No | 정규화된 카테고리 (`ramen`, `sushi`, `tonkatsu`, `yakiniku`, `donburi`, `izakaya`, `other`) |
| `lat` | `DOUBLE PRECISION` | No | 위도 (`idx_restaurants_lat_lng` 복합 인덱스) |
| `lng` | `DOUBLE PRECISION` | No | 경도 (`idx_restaurants_lat_lng` 복합 인덱스) |
| `rating` | `DOUBLE PRECISION` | No | 평점 (`0.0 ~ 5.0`) |
| `user_rating_count` | `INTEGER` | No | 리뷰 건수 |
| `price_label` | `VARCHAR(64)` | Yes | 엔화 가격대 요약 (예: `¥1,000~2,000`) |
| `short_address` | `VARCHAR(300)` | No | 간결한 현지 주소 |
| `photo_refs_json` | `TEXT` | No | JSON 배열 형태의 사진 참조 목록 (최소 1개, 최대 3개 필수) |
| `opening_periods_json` | `TEXT` | No | 주간 영업 구간 배열 JSON (`openDay`, `openHour`, `openMinute`, `closeDay`, `closeHour`, `closeMinute`) |
| `last_known_open_now` | `BOOLEAN` | Yes | 수집 당시 실시간 `openNow` 스냅샷 (`opening_periods_json` 미제공 매장 보조용) |
| `last_synced_at` | `TIMESTAMPTZ` | No | 마지막 외부 데이터 동기화 시각 |

**Indexes**:
- `PRIMARY KEY (place_id)`
- `INDEX idx_restaurants_lat_lng ON restaurants (lat, lng)`
- `INDEX idx_restaurants_category ON restaurants (category)`

---

### 1.2 `synced_grid_cells` Table (`SyncedGridCellEntity`)

특정 도쿄 좌표 격자(소수점 3자리 그리드, 약 100~110m 단위)와 장르 조합이 이미 DB에 수집되었는지 추적하여 중복 외부 API 호출을 차단하는 Read-Through 메타 테이블이다.

| Column | PostgreSQL Type | Nullable | Description |
|--------|-----------------|----------|-------------|
| `grid_key` (PK) | `VARCHAR(96)` | No | `{latE3}:{lngE3}:{mood}` (예: `35690:139701:ramen`) |
| `synced_at` | `TIMESTAMPTZ` | No | 마지막 외부 수집 시각 |
| `expires_at` | `TIMESTAMPTZ` | No | 캐시 갱신 만료 시각 (기본 7일) |

---

### 1.3 In-Memory Caffeine Caches (Spring Boot)

1. **`gridCandidatesCache`**:
   - Key: `{latE3}:{lngE3}:{mood}:{radius}`
   - Value: 역직렬화가 완료된 불변 `List<CachedRestaurantRecord>`
   - TTL: `5분` (최대 2,000 엔트리) - DB 커넥션 획득과 JSON 재파싱을 모두 생략하는 핫 캐시. 응답 직전 `TokyoOpeningHoursEvaluator`로 요청 시점의 마감 임박 및 브레이크 타임 진입 여부를 재평가한다.
2. **`photoUriCache`**:
   - Key: `{photoRef}:{maxWidthPx}`
   - Value: 해석된 공개 CDN `photoUri` (`https://lh3.googleusercontent.com/...`)
   - TTL: `24시간` (최대 5,000 엔트리)

---

## 2. Local Opening-Hours Evaluation Rule (`TokyoOpeningHoursEvaluator`)

저장된 `opening_periods_json`의 각 `OpeningPeriod` (`openDay: 0~6 [Sun~Sat]`, `openHour`, `openMinute`, `closeDay`, `closeHour`, `closeMinute`)를 `ZonedDateTime.now(ZoneId.of("Asia/Tokyo"))`와 대조한다.

1. 자정을 넘기는 심야 영업(예: 토요일 18:00부터 일요일 02:00까지)을 주간 분 단위 오프셋(`0 ~ 10,079분`) 원형 구간으로 변환해 판별한다.
2. 현재 도쿄 시각이 열린 구간 `[openOffset, closeOffset)` 내부에 속하면:
   - `isOpenNow = true`
   - `remainingMinutes = closeOffset - nowOffset` (주간 경계 래핑 보정 포함)
   - `isClosingSoon = remainingMinutes <= 40` (FR-009: 40분 이내 마감 주의 배지)
   - `closesAtLabel = "HH:mm 마감"`
3. 브레이크 타임 구간에 해당하면 `isOpenNow = false`로 판정되어 후보 덱에서 제외된다(헌장 II).

---

## 3. Shared API DTO & Frontend Entity (`RestaurantCandidate`)

Spring Boot가 응답하고 Vite 프론트엔드가 Zod로 검증해 렌더링하는 정규화 카드 DTO다.

| Field | Type | Required | Validation Rule |
|-------|------|----------|-----------------|
| `id` | `string` | Yes | Google Place ID (`ChIJ...`) |
| `name` | `string` | Yes | 표시용 상호명 (한국어 우선) |
| `localName` | `string` | Yes | 현지 일본어 원본 상호명 |
| `category` | `FoodMoodId` | Yes | `ramen \| sushi \| tonkatsu \| yakiniku \| donburi \| izakaya \| other` |
| `categoryLabel` | `string` | Yes | 이모지와 중간점이 없는 한국어 태그 (`라멘/면`, `스시/해산물` 등) |
| `location` | `{ lat: number; lng: number }` | Yes | 식당 위도 및 경도 |
| `distanceMeters` | `number` | Yes | 요청 좌표 기준 정밀 Haversine 거리 (`1 <= distanceMeters <= radius`) |
| `walkingMinutes` | `number` | Yes | `Math.max(1, Math.ceil(distanceMeters / 68))` (도쿄 보행 환산 분) |
| `photos` | `string[]` | Yes | `/api/v1/photos?ref=...&w=720` 배열 (1~3개 필수, 0개는 서버에서 제외) |
| `rating` | `number` | Yes | 기본 `>= 3.8` (`relaxQuality=true` 시 `>= 3.6`) |
| `userRatingCount` | `number` | Yes | 기본 `>= 30` (`relaxQuality=true` 시 `>= 10`) |
| `priceLabel` | `string \| null` | No | 가격대 요약 |
| `isOpenNow` | `true` | Yes | 항상 `true` |
| `closesAtIso` | `string \| null` | No | 현재 영업 구간 종료 시각 (ISO-8601) |
| `closesAtLabel` | `string \| null` | No | `"22:30 마감"` 등 도쿄 시각 표기 |
| `isClosingSoon` | `boolean` | Yes | 마감 40분 이하 남았을 때 `true` |
| `googleMapsDirectionsUrl` | `string` | Yes | `travelmode=walking` + `destination_place_id={id}` 도보 길찾기 URL |
| `shortAddress` | `string` | Yes | 간결한 현지 주소 |

---

## 4. FoodMood, WalkingRadius & Tokyo Presets

### 4.1 `FoodMood` (7종, 텍스트 전용)

| `FoodMoodId` | UI Chip Label | Upstream Query Strategy |
|--------------|---------------|-------------------------|
| `all` | `전체` | `searchNearby` (`restaurant`, `ramen_restaurant`, `sushi_restaurant`, `japanese_restaurant`, `barbecue_restaurant`, `seafood_restaurant`) |
| `ramen` | `라멘/면` | `searchText` (`"ラーメン つけ麺 うどん そば"`, `openNow: true`) |
| `sushi` | `스시/해산물` | `searchText` (`"寿司 海鮮丼 刺身"`, `openNow: true`) |
| `tonkatsu` | `돈카츠/튀김` | `searchText` (`"とんかつ 天ぷら 串カツ"`, `openNow: true`) |
| `yakiniku` | `야키니쿠/육류` | `searchText` (`"焼肉 ステーキ 鉄板焼き すき焼き"`, `openNow: true`) |
| `donburi` | `덮밥/정식` | `searchText` (`"定食 丼 カレー 洋食"`, `openNow: true`) |
| `izakaya` | `이자카야` | `searchText` (`"居酒屋 焼き鳥 もつ焼き"`, `openNow: true`) |

### 4.2 `WalkingRadiusStep` (3단계)
- `walk5`: `400m` (`도보 5분`)
- `walk10`: `800m` (`도보 10분`, 기본값)
- `walk15`: `1200m` (`도보 15분`)

### 4.3 `TokyoPreset` (6대 도쿄 여행 거점)
1. `shinjuku` - 신주쿠역 (`가부키초, 니시신주쿠`, `35.6896, 139.7006`)
2. `shibuya` - 시부야역 (`스크램블, 센타가이`, `35.6580, 139.7016`)
3. `ginza` - 긴자역 (`긴자, 유라쿠초`, `35.6712, 139.7650`)
4. `tokyo_station` - 도쿄역 (`마루노우치, 야에스`, `35.6812, 139.7671`)
5. `asakusa` - 아사쿠사 (`카미나리몬, 센소지`, `35.7111, 139.7964`)
6. `akihabara` - 아키하바라역 (`전기거리, 칸다`, `35.6984, 139.7731`)

---

## 5. Frontend Swipe Session State Machine (`zustand`)

- **Phases**: `locating` -> (`preset_required` | `loading_deck`) -> (`swiping` | `empty_deck` | `error`) -> `matched`
- **State Fields (`SwipeSessionState`)**:
  - `phase`, `context`, `deck`, `passedStack`, `dismissedIds`, `selectedCandidate`, `dataMode`
- **Transitions**:
  - `Swipe Left / 패스`: `deck[0]`을 `passedStack` 및 `dismissedIds`로 이동하고 다음 카드를 활성화한다.
  - `되돌리기 (Undo)`: `passedStack.pop()`을 `deck` 선두로 복원한다.
  - `Swipe Right / 선택`: `selectedCandidate = deck[0]`을 확정하고 요약 모달(`도보 길찾기 시작`)을 노출한다.
