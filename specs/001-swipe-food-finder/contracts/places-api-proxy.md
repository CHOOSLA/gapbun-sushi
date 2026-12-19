# API Contract: Spring Boot Backend REST Endpoints

**Date**: 2026-12-09  
**Feature**: `001-swipe-food-finder`  
**Base URL**: `http://localhost:8080` (Vite 개발 서버에서는 `/api/v1/*` 프록시 또는 `VITE_API_BASE_URL`로 연결)  
**Security Boundary**: `GOOGLE_PLACES_API_KEY`는 오직 Spring Boot 서버 환경변수로만 주입되며 프론트엔드 번들에 노출되지 않는다(헌장 IV).

---

## 1. `GET /api/v1/candidates`

지정 좌표, 도보 반경, 음식 카테고리에 대해 현재 일본 시각(`Asia/Tokyo`) 기준 영업 중(`isOpenNow=true`), 반경 이내, 품질 기준 통과, 사진 보유 조건을 모두 만족하는 식당 카드 목록을 반환한다.

### Query Parameters

| Param | Type | Required | Constraints / Default | Description |
|-------|------|----------|-----------------------|-------------|
| `lat` | `double` | Yes | `-90.0 <= lat <= 90.0` | 기준 위도 |
| `lng` | `double` | Yes | `-180.0 <= lng <= 180.0` | 기준 경도 |
| `radius` | `int` | No | `400 \| 800 \| 1200` (기본 `800`) | 도보 탐색 반경(m) |
| `mood` | `string` | No | `all \| ramen \| sushi \| tonkatsu \| yakiniku \| donburi \| izakaya` (기본 `all`) | 음식 카테고리 |
| `relaxQuality` | `boolean` | No | `false` (기본) | 후보 부족 시 리뷰 수와 평점 하한 완화 여부 (`3.8/30건` -> `3.6/10건`) |

### Backend Execution Pipeline (Read-Through)

1. `gridKey = round3(lat) + ":" + round3(lng) + ":" + mood` 계산.
2. **Tier 1 (Caffeine `gridCandidatesCache`) 히트 시**:
   - DB 조회 및 외부 API 호출 0회.
   - 메모리 스냅샷에 대해 `TokyoOpeningHoursEvaluator`로 요청 시점 실시간 영업 중 여부와 마감 40분 전 배지를 재계산한다.
3. **Tier 2 (PostgreSQL) 및 Tier 3 (Google Places API v1) 조회**:
   - `GOOGLE_PLACES_API_KEY`가 설정되어 있고 `synced_grid_cells`에 유효 기록이 없을 때만 외부 API를 호출해 DB에 Upsert한다.
   - 같은 격자와 카테고리의 첫 조회가 동시에 들어오면 한 요청만 외부 API를 호출하고, 나머지는 저장이 끝나기를 기다렸다가 DB에서 읽는다.
   - 실데이터 모드에서는 영업 정보 기한(`hours_valid_until`)이 지난 식당을 제외한다.
   - 키 미설정 로컬 환경(`dataMode=mock`)에서는 내장된 도쿄와 후쿠오카 거점 시드 데이터를 기반으로 응답한다.
4. `mood`를 지정하면 모든 카드의 `category`는 요청한 카테고리이고, `all`이면 각 식당의 대표 카테고리다.

### Response `200 OK` (`application/json`)

```json
{
  "dataMode": "live",
  "cacheHit": true,
  "serverElapsedMs": 2,
  "context": {
    "lat": 35.6896,
    "lng": 139.7006,
    "radius": 800,
    "mood": "ramen"
  },
  "candidates": [
    {
      "id": "ChIJ...",
      "name": "풍운아 신주쿠 본점",
      "localName": "風雲児 新宿本店",
      "category": "ramen",
      "categoryLabel": "라멘/면",
      "location": { "lat": 35.6871, "lng": 139.6968 },
      "distanceMeters": 410,
      "walkingMinutes": 7,
      "photos": [
        "/api/v1/photos?ref=places%2FChIJ...%2Fphotos%2FAaw_...&w=720"
      ],
      "rating": 4.3,
      "userRatingCount": 3420,
      "priceLabel": "¥1,000~1,500",
      "isOpenNow": true,
      "closesAtIso": "2026-12-09T14:00:00Z",
      "closesAtLabel": "23:00 마감",
      "isClosingSoon": false,
      "googleMapsDirectionsUrl": "https://www.google.com/maps/dir/?api=1&destination=35.687100,139.696800&travelmode=walking&destination_place_id=ChIJ...",
      "shortAddress": "2-14-3 Yoyogi, Shibuya"
    }
  ]
}
```

### Error Responses

- `400 Bad Request`: 유효하지 않은 좌표, 반경, 카테고리 파라미터 (`{ "code": "INVALID_PARAMS", "message": "..." }`)
- `502 Bad Gateway`: 캐시 미스 상태에서 상위 Google Places API 호출 실패 (`{ "code": "UPSTREAM_ERROR", "message": "주변 식당 정보를 불러오지 못했습니다." }`)

---

## 2. `GET /api/v1/photos`

Google Places 사진 참조를 해석하고 Caffeine에 24시간 캐싱하여 API 키 노출과 재호출 지연을 방지한다.

### Query Parameters

| Param | Type | Required | Constraints / Default | Description |
|-------|------|----------|-----------------------|-------------|
| `ref` | `string` | Yes | `^places/[A-Za-z0-9_-]+/photos/[A-Za-z0-9_-]+$` 정규식 검증 필수 (SSRF 차단) | Google Places Photo 리소스 경로 (또는 시드 모드 `mock/{genre}/{1-3}`) |
| `w` | `int` | No | `320 <= w <= 1080` (기본 `720`) | 최대 가로 해상도 (`maxWidthPx`) |

### Response

- `302 Found`: `Location: https://lh3.googleusercontent.com/...` + `Cache-Control: public, max-age=86400`
- `400 Bad Request`: 허용되지 않은 `ref` 형식

---

## 3. `GET /api/v1/presets`

프론트엔드가 GPS 폴백 시 표시할 여행 거점 목록을 반환한다. 같은 도시의 거점은 연속해서 오며, 프론트엔드는 `cityLabel`로 묶어 표시한다.

```json
{
  "presets": [
    { "id": "shinjuku", "cityLabel": "도쿄", "label": "신주쿠역", "subLabel": "가부키초, 니시신주쿠", "lat": 35.6896, "lng": 139.7006 },
    { "id": "shibuya", "cityLabel": "도쿄", "label": "시부야역", "subLabel": "스크램블, 센타가이", "lat": 35.6580, "lng": 139.7016 },
    { "id": "ginza", "cityLabel": "도쿄", "label": "긴자역", "subLabel": "긴자, 유라쿠초", "lat": 35.6712, "lng": 139.7650 },
    { "id": "tokyo_station", "cityLabel": "도쿄", "label": "도쿄역", "subLabel": "마루노우치, 야에스", "lat": 35.6812, "lng": 139.7671 },
    { "id": "asakusa", "cityLabel": "도쿄", "label": "아사쿠사", "subLabel": "카미나리몬, 센소지", "lat": 35.7111, "lng": 139.7964 },
    { "id": "akihabara", "cityLabel": "도쿄", "label": "아키하바라역", "subLabel": "전기거리, 칸다", "lat": 35.6984, "lng": 139.7731 },
    { "id": "tenjin", "cityLabel": "후쿠오카", "label": "텐진역", "subLabel": "지하상가, 이와타야", "lat": 33.5913, "lng": 130.3986 },
    { "id": "daimyo", "cityLabel": "후쿠오카", "label": "다이묘", "subLabel": "니시도리, 아카사카", "lat": 33.5881, "lng": 130.3938 },
    { "id": "imaizumi", "cityLabel": "후쿠오카", "label": "이마이즈미", "subLabel": "케고, 국체도로", "lat": 33.5849, "lng": 130.3984 },
    { "id": "yakuin", "cityLabel": "후쿠오카", "label": "야쿠인역", "subLabel": "와타나베도리, 시로가네", "lat": 33.5824, "lng": 130.4017 },
    { "id": "nakasu", "cityLabel": "후쿠오카", "label": "나카스", "subLabel": "포장마차 거리, 카와바타", "lat": 33.5935, "lng": 130.4056 },
    { "id": "hakata_station", "cityLabel": "후쿠오카", "label": "하카타역", "subLabel": "하카타구치, 치쿠시구치", "lat": 33.5900, "lng": 130.4207 }
  ]
}
```
