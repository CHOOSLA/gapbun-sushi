# Data Model: 갑분스시 (001-swipe-food-finder)

**Date**: 2026-12-09  
**Spec**: [spec.md](./spec.md) | **Research**: [research.md](./research.md)

## 1. Backend Persistence Model (PostgreSQL + JPA)

### 1.1 `restaurants` Table (`RestaurantEntity`)

외부 Google Places API로부터 수집 및 정규화된 식당 마스터 테이블이다. `(lat, lng)` 복합 인덱스를 통해 반경 바운딩 박스 조회를 수 밀리초 내에 처리한다.

| Column | PostgreSQL Type | Nullable | Description |
|--------|-----------------|----------|-------------|
| `place_id` (PK) | `VARCHAR(128)` | No | Google Place ID (`ChIJ...`) |
| `name_ko` | `VARCHAR(200)` | No | 한국어 또는 표시용 상호명 |
| `name_local` | `VARCHAR(200)` | No | 일본어 현지 원본 상호명 (확정 화면 병기용, FR-012). 일본어 이름을 받지 못하면 `name_ko`와 같다 |
| `category` | `VARCHAR(32)` | No | 대표 카테고리 (`ramen`, `sushi`, `tonkatsu`, `yakiniku`, `donburi`, `izakaya`, `other`). 대표 타입, 이름, 검색 카테고리, 보조 타입 순으로 정하며 `all` 덱의 라벨로 쓴다 |
| `lat` | `DOUBLE PRECISION` | No | 위도 (`idx_restaurants_lat_lng` 복합 인덱스) |
| `lng` | `DOUBLE PRECISION` | No | 경도 (`idx_restaurants_lat_lng` 복합 인덱스) |
| `rating` | `DOUBLE PRECISION` | No | 평점 (`0.0 ~ 5.0`) |
| `user_rating_count` | `INTEGER` | No | 리뷰 건수 |
| `price_label` | `VARCHAR(64)` | Yes | 엔화 가격대 요약 (예: `¥1,000~2,000`) |
| `short_address` | `VARCHAR(300)` | No | 간결한 현지 주소. Google이 주소를 주지 않으면 `주소 정보 없음` |
| `photo_refs_json` | `TEXT` | No | JSON 배열 형태의 사진 참조 목록 (최소 1개, 최대 3개 필수) |
| `opening_periods_json` | `TEXT` | No | 주간 영업 구간 배열 JSON (`openDay`, `openHour`, `openMinute`, `closeDay`, `closeHour`, `closeMinute`) |
| `last_known_open_now` | `BOOLEAN` | Yes | 수집 당시 실시간 `openNow` 스냅샷 (`opening_periods_json` 미제공 매장 보조용) |
| `dated_periods_json` | `TEXT` | Yes | 수집일부터 7일간의 날짜별 영업 구간 JSON (`opensAt`, `closesAt`). 임시 휴무와 특별 영업시간이 반영된 값이다. 빈 배열은 7일 내내 휴무, `NULL`은 Google이 제공하지 않은 경우다 |
| `hours_valid_until` | `TIMESTAMPTZ` | Yes | 영업 정보를 믿을 수 있는 기한. 실데이터 모드에서는 이 시각이 지난 식당을 후보에서 제외한다 (시드는 `NULL`) |
| `last_synced_at` | `TIMESTAMPTZ` | No | 마지막 외부 데이터 동기화 시각 |

**Indexes**:
- `PRIMARY KEY (place_id)`
- `INDEX idx_restaurants_lat_lng ON restaurants (lat, lng)`
- `INDEX idx_restaurants_category ON restaurants (category)`

---

### 1.2 `synced_grid_cells` Table (`SyncedGridCellEntity`)

특정 좌표 격자(소수점 3자리 그리드, 약 100~110m 단위)와 장르 조합이 이미 DB에 수집되었는지 추적하여 중복 외부 API 호출을 차단하는 Read-Through 메타 테이블이다.

| Column | PostgreSQL Type | Nullable | Description |
|--------|-----------------|----------|-------------|
| `grid_key` (PK) | `VARCHAR(96)` | No | `{latE3}:{lngE3}:{mood}` (예: `35690:139701:ramen`) |
| `synced_at` | `TIMESTAMPTZ` | No | 마지막 외부 수집 시각 |
| `expires_at` | `TIMESTAMPTZ` | No | 캐시 갱신 만료 시각. 수집일을 포함한 7일이 끝나는 도쿄 자정이며(`app.places.grid-ttl-days`가 더 짧으면 그 시각), 함께 수집한 식당의 `hours_valid_until`과 같다 |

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

### 1.4 `restaurant_moods` Table (`RestaurantEntity.moods`)

식당이 어떤 카테고리 검색에서 나왔는지 기록한다. 한 식당이 돈카츠와 덮밥 검색에 모두 나오면 두 행이 남고 두 카테고리 덱에 모두 표시된다(FR-008).

| Column | PostgreSQL Type | Nullable | Description |
|--------|-----------------|----------|-------------|
| `place_id` (PK, FK) | `VARCHAR(128)` | No | `restaurants.place_id` |
| `mood` (PK) | `VARCHAR(32)` | No | 이 식당을 돌려준 검색 카테고리 (`all` 제외) |

카테고리 조회는 `restaurants.category`가 같거나 이 테이블에 기록된 식당을 모두 포함한다.

---

## 2. Local Opening-Hours Evaluation Rule (`TokyoOpeningHoursEvaluator`)

저장된 `opening_periods_json`의 각 `OpeningPeriod` (`openDay: 0~6 [Sun~Sat]`, `openHour`, `openMinute`, `closeDay`, `closeHour`, `closeMinute`)를 `ZonedDateTime.now(ZoneId.of("Asia/Tokyo"))`와 대조한다. 일본은 전국이 같은 시간대를 쓰므로 후쿠오카 식당도 같은 기준으로 판별한다.

1. 자정을 넘기는 심야 영업(예: 토요일 18:00부터 일요일 02:00까지)을 주간 분 단위 오프셋(`0 ~ 10,079분`) 원형 구간으로 변환해 판별한다.
2. 현재 도쿄 시각이 열린 구간 `[openOffset, closeOffset)` 내부에 속하면:
   - `isOpenNow = true`
   - `remainingMinutes = closeOffset - nowOffset` (주간 경계 래핑 보정 포함)
   - `isClosingSoon = remainingMinutes <= 40` (FR-009: 40분 이내 마감 주의 배지)
   - `closesAtLabel = "HH:mm 마감"`
3. 브레이크 타임 구간에 해당하면 `isOpenNow = false`로 판정되어 후보 덱에서 제외된다(헌장 II).

### 2.1 날짜별 영업 구간 우선 적용

주간 영업 구간은 임시 휴무와 특별 영업시간을 담지 않는다. 실데이터는 Google `currentOpeningHours`(요청일 0시부터 7일치)를 `dated_periods_json`에 저장해 먼저 적용한다.

1. `hours_valid_until` 이전이고 `dated_periods_json`이 있으면 날짜별 구간만으로 판별한다. 구간이 없는 날은 주간 영업일이라도 휴무다.
2. 7일 범위 끝에서 잘린 구간은 `closesAt`이 `null`이며, 마감 시각은 주간 영업 구간에서 가져온다. 주간 마감이 오늘 안에 끝나 이 구간과 맞지 않으면 마감 시각 없이 영업 중으로만 표시한다.
3. `businessStatus`가 `OPERATIONAL`이 아닌 식당은 영업 구간 없이 저장해 항상 제외한다.
4. 실데이터 모드에서 `hours_valid_until`이 없거나 지난 식당은 후보에서 제외한다. 날짜별 구간을 저장하지 않던 이전 버전의 수집분은 실데이터 모드로 시작할 때 한 번 비우고 다시 수집한다.

---

## 3. Shared API DTO & Frontend Entity (`RestaurantCandidate`)

Spring Boot가 응답하고 Vite 프론트엔드가 Zod로 검증해 렌더링하는 정규화 카드 DTO다.

| Field | Type | Required | Validation Rule |
|-------|------|----------|-----------------|
| `id` | `string` | Yes | Google Place ID (`ChIJ...`) |
| `name` | `string` | Yes | 표시용 상호명 (한국어 우선) |
| `localName` | `string` | Yes | 현지 일본어 원본 상호명 |
| `category` | `FoodMoodId` | Yes | `ramen \| sushi \| tonkatsu \| yakiniku \| donburi \| izakaya \| other`. 카테고리를 지정한 조회는 요청한 값, `all` 조회는 식당의 대표 카테고리 |
| `categoryLabel` | `string` | Yes | 이모지와 중간점이 없는 한국어 태그 (`라멘/면`, `스시/해산물` 등) |
| `location` | `{ lat: number; lng: number }` | Yes | 식당 위도 및 경도 |
| `distanceMeters` | `number` | Yes | 요청 좌표 기준 정밀 Haversine 거리 (`1 <= distanceMeters <= radius`) |
| `walkingMinutes` | `number` | Yes | `Math.max(1, Math.ceil(distanceMeters / 68))` (도심 보행 환산 분) |
| `photos` | `string[]` | Yes | `/api/v1/photos?ref=...&w=720` 배열 (1~3개 필수, 0개는 서버에서 제외) |
| `rating` | `number` | Yes | 기본 `>= 3.8` (`relaxQuality=true` 시 `>= 3.6`) |
| `userRatingCount` | `number` | Yes | 기본 `>= 30` (`relaxQuality=true` 시 `>= 10`) |
| `priceLabel` | `string \| null` | No | 가격대 요약 |
| `isOpenNow` | `true` | Yes | 항상 `true` |
| `closesAtIso` | `string \| null` | No | 현재 영업 구간 종료 시각 (ISO-8601) |
| `closesAtLabel` | `string \| null` | No | `"22:30 마감"` 등 일본 시각 표기 |
| `isClosingSoon` | `boolean` | Yes | 마감 40분 이하 남았을 때 `true` |
| `googleMapsDirectionsUrl` | `string` | Yes | `travelmode=walking` + `destination_place_id={id}` 도보 길찾기 URL |
| `shortAddress` | `string` | Yes | 간결한 현지 주소 |

---

## 4. FoodMood, WalkingRadius & Hub Presets

### 4.1 `FoodMood` (7종, 텍스트 전용)

| `FoodMoodId` | UI Chip Label | Upstream Query Strategy |
|--------------|---------------|-------------------------|
| `all` | `전체` | `searchNearby` (`restaurant`, `ramen_restaurant`, `sushi_restaurant`, `japanese_restaurant`, `barbecue_restaurant`, `seafood_restaurant`) |
| `ramen` | `라멘/면` | `searchText` (`"ラーメン つけ麺 うどん そば"`) |
| `sushi` | `스시/해산물` | `searchText` (`"寿司 海鮮丼 刺身"`) |
| `tonkatsu` | `돈카츠/튀김` | `searchText` (`"とんかつ 天ぷら 串カツ"`) |
| `yakiniku` | `야키니쿠/육류` | `searchText` (`"焼肉 ステーキ 鉄板焼き すき焼き"`) |
| `donburi` | `덮밥/정식` | `searchText` (`"定食 丼 カレー 洋食"`) |
| `izakaya` | `이자카야` | `searchText` (`"居酒屋 焼き鳥 もつ焼き"`) |

`searchText`는 영업 여부와 관계없이 최대 2쪽(40곳)까지 수집한다. 영업 여부는 요청 시점에 로컬에서 판별하므로 수집할 때 닫혀 있던 식당도 문을 여는 시각부터 노출된다. 모든 검색은 전체 필드를 받는 `languageCode: ko` 요청과 이름만 받는 `languageCode: ja` 요청을 동시에 보낸다.

### 4.2 `WalkingRadiusStep` (3단계)
- `walk5`: `400m` (`도보 5분`)
- `walk10`: `800m` (`도보 10분`, 기본값)
- `walk15`: `1200m` (`도보 15분`)

### 4.3 `HubPreset` (도시별 여행 거점)

| `cityLabel` | `id` | `label` | `subLabel` | `lat, lng` |
|---|---|---|---|---|
| 도쿄 | `shinjuku` | 신주쿠역 | 가부키초, 니시신주쿠 | `35.6896, 139.7006` |
| 도쿄 | `shibuya` | 시부야역 | 스크램블, 센타가이 | `35.6580, 139.7016` |
| 도쿄 | `ginza` | 긴자역 | 긴자, 유라쿠초 | `35.6712, 139.7650` |
| 도쿄 | `tokyo_station` | 도쿄역 | 마루노우치, 야에스 | `35.6812, 139.7671` |
| 도쿄 | `asakusa` | 아사쿠사 | 카미나리몬, 센소지 | `35.7111, 139.7964` |
| 도쿄 | `akihabara` | 아키하바라역 | 전기거리, 칸다 | `35.6984, 139.7731` |
| 후쿠오카 | `tenjin` | 텐진역 | 지하상가, 이와타야 | `33.5913, 130.3986` |
| 후쿠오카 | `daimyo` | 다이묘 | 니시도리, 아카사카 | `33.5881, 130.3938` |
| 후쿠오카 | `imaizumi` | 이마이즈미 | 케고, 국체도로 | `33.5849, 130.3984` |
| 후쿠오카 | `yakuin` | 야쿠인역 | 와타나베도리, 시로가네 | `33.5824, 130.4017` |
| 후쿠오카 | `nakasu` | 나카스 | 포장마차 거리, 카와바타 | `33.5935, 130.4056` |
| 후쿠오카 | `hakata_station` | 하카타역 | 하카타구치, 치쿠시구치 | `33.5900, 130.4207` |

후쿠오카 거점은 텐진 일대에 네 곳(텐진역, 다이묘, 이마이즈미, 야쿠인역)을 두고 나카스와 하카타역을 더한다. 후쿠오카 거점 좌표는 OpenStreetMap의 역과 동네 위치를 따른다.

### 4.4 GPS 서비스 지역

GPS 좌표가 아래 범위 안이면 그 좌표로 바로 조회하고, 밖이면 거점 선택 화면을 연다. 백엔드는 좌표의 지역을 제한하지 않는다.

| 지역 | 위도 | 경도 | 포함 범위 |
|---|---|---|---|
| 도쿄 | `35.50 ~ 35.85` | `139.50 ~ 139.95` | 도쿄 23구 |
| 후쿠오카 | `33.48 ~ 33.72` | `130.25 ~ 130.56` | 후쿠오카 시내, 후쿠오카 공항, 다자이후 |

---

## 5. Frontend Swipe Session State Machine (`zustand`)

- **Phases**: `locating` -> (`preset_required` | `loading_deck`) -> (`swiping` | `empty_deck` | `error`) -> `matched`
- **State Fields (`SwipeSessionState`)**:
  - `phase`, `context`, `deck`, `passedStack`, `dismissedIds`, `selectedCandidate`, `dataMode`
- **Transitions**:
  - `Swipe Left / 패스`: `deck[0]`을 `passedStack` 및 `dismissedIds`로 이동하고 다음 카드를 활성화한다.
  - `되돌리기 (Undo)`: `passedStack.pop()`을 `deck` 선두로 복원한다.
  - `Swipe Right / 선택`: `selectedCandidate = deck[0]`을 확정하고 요약 모달(`도보 길찾기 시작`)을 노출한다.
