# Quickstart & End-to-End Validation Guide: 갑분스시

**Feature**: `001-swipe-food-finder`  
**Stack**: `frontend/` (Vite + React + TypeScript) + `backend/` (Spring Boot 3.5 + Java 17+ + PostgreSQL + Caffeine)  
**References**: [spec.md](./spec.md) | [data-model.md](./data-model.md) | [contracts/places-api-proxy.md](./contracts/places-api-proxy.md)

## 1. Prerequisites

- **Java**: JDK 17 이상 (`java -version`)
- **Docker**: PostgreSQL 로컬 컨테이너 구동용 (`docker compose up -d postgres`)
- **Node.js & pnpm**: Node 20 이상 및 `pnpm`
- **Google Maps Platform API Key** *(선택 사항 - 미설정 시 도쿄와 후쿠오카 거점 시드 데이터가 자동 적재되어 즉시 검증 가능)*

## 2. Database & Backend Startup (`backend/`)

프로젝트 루트(`C:\Users\cnckd\Dev\Frontend\gapbun-sushi`)에서 PostgreSQL을 기동하고 Spring Boot 서버를 실행한다.

```powershell
# 1. PostgreSQL 컨테이너 기동 (포트 5432)
docker compose up -d postgres

# 2. (선택) 실제 Google Places API 연동 시 환경변수 주입
$env:GOOGLE_PLACES_API_KEY="your_google_places_api_key"

# 3. 백엔드 테스트 및 서버 실행 (포트 8080). 테스트는 키가 있어도 Google을 호출하지 않는다
Set-Location backend
.\gradlew.bat test
.\gradlew.bat bootRun
```

> Docker 없이 인메모리 DB 시드로 빠르게 확인하려면 `.\gradlew.bat bootRun --args="--spring.profiles.active=local-mem"`으로 기동한다.

## 3. Frontend Startup (`frontend/`)

새 터미널에서 Vite 개발 서버를 실행한다(`/api/v1` 요청은 자동으로 `http://localhost:8080`으로 프록시된다).

```powershell
Set-Location C:\Users\cnckd\Dev\Frontend\gapbun-sushi\frontend
pnpm install
pnpm typecheck
pnpm test
pnpm dev
```

브라우저에서 `http://localhost:5173`에 접속한다.

## 4. End-to-End Verification Scenarios

### 시나리오 A - 핫 캐시 히트 저지연 응답 검증 (20ms 이하)
1. `GET http://localhost:8080/api/v1/candidates?lat=35.6896&lng=139.7006&radius=800&mood=all`을 2회 호출한다.
2. 두 번째 호출 응답 JSON에서 `cacheHit: true` 및 `serverElapsedMs <= 20`이 충족되는지 확인한다.

### 시나리오 B - 한국 접속 거점 폴백 및 스와이프 길찾기 연결 (P1, P3)
1. 모바일 뷰포트(`393x852`)로 `http://localhost:5173`에 접속하면 서비스 지역 밖임을 감지해 도쿄와 후쿠오카 거점을 도시별로 묶은 선택 창이 열리는지 확인한다.
2. 신주쿠역이나 텐진역을 선택하면 검색창과 리뷰 본문, 이모지, 중간점 없이 음식 사진과 도보 시간 중심의 카드가 렌더링되는지 확인한다.
3. 좌우 스와이프와 되돌리기 버튼이 정상 동작하고, 오른쪽 선택 시 일본어 현지 상호명과 도보 길찾기 시작 버튼이 제공되는지 확인한다.
4. 브라우저 위치를 텐진(`33.5913, 130.3986`)으로 바꿔 다시 접속하면 거점 선택 창 없이 현재 위치 기준 덱이 열리는지 확인한다.

### 시나리오 C - 로컬 영업시간 엔진 브레이크 타임 및 마감 임박 검증 (헌장 II, FR-009)
1. `.\gradlew.bat test` 실행 시 `TokyoOpeningHoursEvaluatorTest`에서 브레이크 타임 매장이 제외되고, 마감 40분 전 매장에 `isClosingSoon: true`가 부여되며, 자정 넘김 심야 영업과 임시 휴무, 특별 영업시간이 정확히 판별되는지 확인한다.
2. 같은 실행에서 `CandidateServiceTest`가 실데이터 모드의 규칙(수집 뒤에 문을 연 식당 노출, 영업 정보 만료 시 재수집, 여러 카테고리 덱 유지)을 검증하는지 확인한다.

### 시나리오 D - 주변 음식점 이어서 조회 (FR-013, FR-014)
1. `GOOGLE_PLACES_API_KEY`를 설정한 서버에서 `GET http://localhost:8080/api/v1/candidates?lat=33.5913&lng=130.3986&radius=800&mood=all`을 호출하면 `depth: 0`과 1 이상의 `remaining`이 오는지 확인한다. 이 호출은 Google 검색을 2회 사용한다.
2. 같은 주소에 `&depth=1`을 붙여 호출하면 후보가 늘고 `depth: 1`이 오는지 확인한다. 같은 요청을 다시 보내면 Google을 호출하지 않고 같은 결과가 온다.
3. 앱에서 남은 카드가 3장 이하가 될 때까지 넘기면 덱 뒤에 새 식당이 이어지는지 확인한다.
