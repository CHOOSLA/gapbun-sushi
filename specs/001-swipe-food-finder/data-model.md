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
| `name_local` | `VARCHAR(200)` | No | 일본어 현지 원본 상호명 (확정 화면 병기용, FR-012). 일본어 이름을 받지 못하면 `name_ko`와 같고, 나중에 받으면 채운다 |
| `category` | `VARCHAR(32)` | No | 대표 카테고리 (`ramen`, `sushi`, `tonkatsu`, `yakiniku`, `donburi`, `izakaya`, `hotpot`, `western`, `asian`, `cafe`, `other`). 대표 타입, 표시용 이름, 일본어 이름, 검색 카테고리, 보조 타입 순으로 정하며 `all` 덱의 라벨로 쓴다. `all` 검색은 카테고리 검색이 정한 값을 바꾸지 않지만, `cafe`로 저장된 곳이 식당으로 나오면 바꾼다 |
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

어디를 이미 수집했는지 기록해 중복 외부 API 호출을 차단하는 Read-Through 메타 테이블이다. 한 행은 기준 위치와 도보 반경의 첫 조회(소수점 3자리 격자, 약 110m 단위) 또는 이어서 조회한 구역(Section 1.5) 하나다.

| Column | PostgreSQL Type | Nullable | Description |
|--------|-----------------|----------|-------------|
| `grid_key` (PK) | `VARCHAR(96)` | No | 첫 조회는 `{latE3}:{lngE3}:{mood}:{radius}` (예: `35690:139701:ramen:800`), 이어서 조회한 구역은 `tile:{level}:{row}:{col}:{mood}` (예: `tile:1:8397:32599:all`) |
| `synced_at` | `TIMESTAMPTZ` | No | 마지막 외부 수집 시각 |
| `expires_at` | `TIMESTAMPTZ` | No | 캐시 갱신 만료 시각. 수집일을 포함한 7일이 끝나는 도쿄 자정이며(`app.places.grid-ttl-days`가 더 짧으면 그 시각), 함께 수집한 식당의 `hours_valid_until`과 같다 |
| `truncated` | `BOOLEAN` | Yes | 외부 검색이 결과를 다 돌려주지 못했으면 `true`. `false`면 그 범위에는 더 찾을 식당이 없다. 이 컬럼이 없던 버전의 행은 `null`이며 `true`로 본다 |

---

### 1.3 In-Memory Caffeine Caches (Spring Boot)

1. **`gridCandidatesCache`**:
   - Key: `{latE3}:{lngE3}:{mood}:{radius}@{lat},{lng}`. 같은 격자라도 위치가 다르면 반경 끝의 식당과 남은 구역이 다르므로 요청 좌표까지 넣는다
   - Value: `CandidateSnapshot`(역직렬화가 완료된 불변 `List<CachedRestaurantRecord>`, `depth`, `remaining`)
   - TTL: `5분` (최대 2,000 엔트리) - DB 커넥션 획득과 JSON 재파싱을 모두 생략하는 핫 캐시. 응답 직전 `TokyoOpeningHoursEvaluator`로 요청 시점의 마감 임박 및 브레이크 타임 진입 여부를 재평가한다.
2. **`photoUriCache`**:
   - Key: `{photoRef}:{maxWidthPx}`
   - Value: 해석된 공개 CDN `photoUri` (`https://lh3.googleusercontent.com/...`)
   - TTL: `24시간` (최대 5,000 엔트리)

---

### 1.4 `restaurant_moods` Table (`RestaurantEntity.moods`)

식당이 어떤 카테고리 검색에서 나왔는지 기록한다. 한 식당이 돈카츠와 덮밥 검색에 모두 나오면 두 행이 남고 두 카테고리 덱에 모두 표시된다(FR-008). 다만 대표 타입이 `ramen`, `sushi`, `tonkatsu`, `yakiniku` 가운데 하나로 정해지는 식당은 이 가운데 다른 카테고리 검색에 나와도 기록하지 않는다. 라멘도 파는 회전초밥집은 라멘 검색에 나오지만 라멘 덱에는 넣지 않는다.

| Column | PostgreSQL Type | Nullable | Description |
|--------|-----------------|----------|-------------|
| `place_id` (PK, FK) | `VARCHAR(128)` | No | `restaurants.place_id` |
| `mood` (PK) | `VARCHAR(32)` | No | 이 식당을 돌려준 검색 카테고리 (`all` 제외) |

카테고리 조회는 `restaurants.category`가 같거나 이 테이블에 기록된 식당을 모두 포함한다. `all` 조회는 `category`가 `cafe`인 곳을 제외한 모든 식당을 포함한다.

---

### 1.5 수집 구역 (`SearchTile`, `SearchAreaPlanner`)

외부 검색은 한 번에 20곳까지만 돌려주므로 도보 반경을 사각 구역으로 나눠 가까운 곳부터 하나씩 수집한다. 구역은 위경도에 고정되어 있어 기준 위치가 조금 달라도 같은 구역을 다시 수집하지 않는다.

| `level` | 한 변 (위경도) | 텐진 기준 크기 | 쓰임 |
|---|---|---|---|
| 0 | `0.008` | 약 890m x 740m | 카테고리 조회의 시작 크기 |
| 1 | `0.004` | 약 450m x 370m | `all` 조회의 시작 크기 |
| 2, 3 | `0.002`, `0.001` | 약 220m x 190m, 110m x 90m | 식당이 몰린 곳을 나눈 크기 |
| 4 | `0.0005` | 약 56m x 46m | 가장 작은 크기 |

1. 첫 조회는 기준 위치가 속한 격자의 중심에서 도보 반경보다 80m 넓게 최대 20곳을 받는다. 같은 격자 어디에서 요청해도 도보 반경이 그 원에 들어가므로 같은 기록을 쓰고, 같은 자리에서 더 넓은 반경으로 조회한 기록도 쓴다.
2. 첫 조회가 범위 안의 식당을 다 받았으면(`truncated = false`) 구역을 나누지 않는다.
3. 아니면 반경에 걸치는 구역 가운데 수집하지 않은 구역을 고른다. 순서는 `기준 위치에서 구역 중심까지의 거리 + level x 400m`가 작은 것부터다.
4. 구역의 결과가 잘렸으면 그 구역을 넷으로 나눠 각각을 새 구역으로 본다. `level` 4는 더 나누지 않는다.
5. 조회 응답의 `depth`는 반경에 걸치는 구역 가운데 수집한 수이고, `remaining`은 남은 수다. 잘린 구역을 나누면 `remaining`이 늘어난다.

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

주간 영업 구간은 임시 휴무와 특별 영업시간을 담지 않는다. 실데이터는 Google `currentOpeningHours`(요청일 0시부터 7일치)를 `dated_periods_json`에 저장해 먼저 적용한다. 날짜는 각 시각에 함께 오는 `date`를 쓰고, 없을 때만 요일을 요청일부터 7일 안의 날짜로 바꾼다. 요청하는 사이에 일본이 자정을 넘기면 7일 범위가 다음 날부터 시작해 요일만으로는 마지막 날을 일주일 앞으로 잘못 읽기 때문이다.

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
| `localName` | `string` | Yes | 현지 일본어 원본 상호명. 일본어 이름을 받지 못하면 `name`과 같으며, `name`과 같으면 화면에 따로 표시하지 않는다 |
| `category` | `FoodMoodId` | Yes | `ramen \| sushi \| tonkatsu \| yakiniku \| donburi \| izakaya \| hotpot \| western \| asian \| cafe \| other`. 카테고리를 지정한 조회는 요청한 값, `all` 조회는 식당의 대표 카테고리 |
| `categoryLabel` | `string` | Yes | 이모지와 중간점이 없는 한국어 태그 (`라멘/면`, `스시/해산물` 등) |
| `location` | `{ lat: number; lng: number }` | Yes | 식당 위도 및 경도 |
| `distanceMeters` | `number` | Yes | 요청 좌표 기준 정밀 Haversine 거리 (`1 <= distanceMeters <= radius`) |
| `walkingMinutes` | `number` | Yes | `Math.max(1, Math.ceil(distanceMeters / 68))` (도심 보행 환산 분) |
| `photos` | `string[]` | Yes | `/api/v1/photos?ref=...&w=720` 배열 (1~3개 필수, 0개는 서버에서 제외) |
| `rating` | `number` | Yes | 기본 `>= 3.8` (`relaxQuality=true` 시 `>= 3.0`) |
| `userRatingCount` | `number` | Yes | 기본 `>= 30` (`relaxQuality=true` 시 `>= 5`) |
| `priceLabel` | `string \| null` | No | 가격대 요약 |
| `isOpenNow` | `true` | Yes | 항상 `true` |
| `closesAtIso` | `string \| null` | No | 현재 영업 구간 종료 시각 (ISO-8601) |
| `closesAtLabel` | `string \| null` | No | `"22:30 마감"` 등 일본 시각 표기 |
| `isClosingSoon` | `boolean` | Yes | 마감 40분 이하 남았을 때 `true` |
| `googleMapsDirectionsUrl` | `string` | Yes | `travelmode=walking` + `destination_place_id={id}` 도보 길찾기 URL |
| `shortAddress` | `string` | Yes | 간결한 현지 주소 |

---

## 4. FoodMood, WalkingRadius & Hub Presets

### 4.1 `FoodMood` (11종, 텍스트 전용)

| `FoodMoodId` | UI Chip Label | Upstream Query Strategy |
|--------------|---------------|-------------------------|
| `all` | `전체` | `searchNearby`, `includedTypes`에 `restaurant`와, `restaurant` 없이 세부 타입만 붙은 곳을 위한 식사 타입 44개(`japanese_restaurant`, `noodle_shop`, `thai_restaurant`, `meal_takeaway` 등). 요청당 상한은 50개다. 호텔, 상점, 카페 계열은 `excludedPrimaryTypes`로 제외 |
| `ramen` | `라멘/면` | `searchText` (`"ラーメン つけ麺 うどん そば"`) |
| `sushi` | `스시/해산물` | `searchText` (`"寿司 海鮮丼 刺身"`) |
| `tonkatsu` | `돈카츠/튀김` | `searchText` (`"とんかつ 天ぷら 串カツ"`) |
| `yakiniku` | `야키니쿠/육류` | `searchText` (`"焼肉 ステーキ 鉄板焼き すき焼き"`) |
| `donburi` | `덮밥/정식` | `searchText` (`"定食 丼 カレー 洋食"`) |
| `izakaya` | `이자카야` | `searchText` (`"居酒屋 焼き鳥 もつ焼き"`) |
| `hotpot` | `전골/나베` | `searchText` (`"もつ鍋 水炊き しゃぶしゃぶ すき焼き"`) |
| `western` | `카레/양식` | `searchNearby`, `includedPrimaryTypes`에 `japanese_curry_restaurant`, `western_restaurant`, `italian_restaurant`, `hamburger_restaurant` 등 |
| `asian` | `중식/아시아` | `searchNearby`, `includedPrimaryTypes`에 `chinese_restaurant`, `korean_restaurant`, `thai_restaurant`, `indian_restaurant` 등 |
| `cafe` | `카페/디저트` | `searchNearby`, `includedPrimaryTypes`에 `cafe`, `coffee_shop`, `bakery`, `dessert_shop` 등 |

Google 장소 타입만으로 구분되는 카테고리는 타입으로, 메뉴 이름이 필요한 카테고리는 일본어 문구로 검색한다. 어느 쪽이든 영업 여부와 관계없이 한 번에 20곳을 수집한다. 영업 여부는 요청 시점에 로컬에서 판별하므로 수집할 때 닫혀 있던 식당도 문을 여는 시각부터 노출된다. 모든 검색은 전체 필드를 받는 `languageCode: ko` 요청과 이름만 받는 `languageCode: ja` 요청을 동시에 보낸다.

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
  - `phase`, `context`, `deck`, `passedStack`, `dismissedIds`, `selectedCandidate`, `dataMode`, `depth`, `remaining`, `isCollecting`, `canAutoCollect`, `collectError`
- **Transitions**:
  - `Swipe Left / 패스`: `deck[0]`을 `passedStack` 및 `dismissedIds`로 이동하고 다음 카드를 활성화한다.
  - `되돌리기 (Undo)`: `passedStack.pop()`을 `deck` 선두로 복원한다.
  - `Swipe Right / 선택`: `selectedCandidate = deck[0]`을 확정하고 요약 모달(`도보 길찾기 시작`)을 노출한다.
  - `이어서 조회 (collectMore)`: 덱을 받거나 카드를 넘긴 뒤 `deck`이 3장 이하이고 `remaining`이 있으면 `depth + 1`로 한 번 조회해, 덱과 `dismissedIds`에 없는 식당만 `deck` 뒤에 붙인다. 한 번에 하나만 실행한다. 새 식당이 없거나 실패하면 `canAutoCollect`를 끄고 사용자가 직접 요청할 때까지 멈추며, 실패한 이유는 `collectError`에 남긴다.
  - `반경 넓히기`, `품질 기준 낮추기`: `passedStack`과 `dismissedIds`를 유지한 채 덱을 다시 받는다. 위치나 카테고리를 바꾸거나 반경을 좁히면 비운다.
