# 갑분스시 (Gapbun-Sushi)

도쿄와 후쿠오카 여행 중 검색창 입력이나 긴 리뷰 비교 없이 현재 위치 기반으로 당장 영업 중인 도보권 식당을 사진, 도보 소요 시간, 카테고리만으로 빠르게 선택하고 외부 지도 도보 길찾기로 연결하는 웹 서비스입니다. `github/spec-kit` 기반 Spec-Driven Development(SDD) 절차로 설계 및 구현되었습니다.

## 아키텍처 구성

- **`frontend/`**: Vite 6, React 19, TypeScript (Strict), Tailwind CSS v4, `motion`, `zustand`, `zod` (FSD-Lite 구조)
  - 오프화이트 배경과 잉크 블랙 타이포그래피 중심의 모바일 우선(`100dvh`) 에디토리얼 UI
  - 60fps 터치 드래그 스와이프, LIFO 되돌리기(Undo) 상태 머신, 다음 카드 이미지 선로딩
- **`backend/`**: Spring Boot 3.5 (Java 17+), PostgreSQL 16, Caffeine 로컬 인메모리 캐시
  - **3계층 공간 Read-Through 캐싱**: Caffeine 불변 스냅샷 핫 캐시(20ms 이하 응답) -> PostgreSQL `(lat, lng)` 복합 인덱스 바운딩 박스 조회 및 정밀 Haversine 거리 필터 -> Google Places API (New) 하이브리드 수집(`searchNearby` 및 `searchText`)
  - **`TokyoOpeningHoursEvaluator`**: 임시 휴무와 특별 영업시간이 반영된 7일치 날짜별 영업 구간을 먼저, 없으면 주간 영업 구간(브레이크 타임 및 자정 넘김 심야 영업 포함)을 요청 시점의 `Asia/Tokyo` 현재 시각과 대조하여 미영업 매장을 실시간 배제하고 마감 40분 전 매장에 마감 임박 상태를 부여
  - **사진 지연 프록시 (`/api/v1/photos`)**: 허용 경로 정규식 검증(SSRF 차단)과 24시간 CDN URL 캐싱으로 `GOOGLE_PLACES_API_KEY` 서버 경계 은닉

## SDD 산출물

- 프로젝트 헌장: [.specify/memory/constitution.md](./.specify/memory/constitution.md)
- 기능 명세서: [specs/001-swipe-food-finder/spec.md](./specs/001-swipe-food-finder/spec.md)
- 기술 구현 계획: [specs/001-swipe-food-finder/plan.md](./specs/001-swipe-food-finder/plan.md)
- 데이터 모델: [specs/001-swipe-food-finder/data-model.md](./specs/001-swipe-food-finder/data-model.md)
- API 계약: [specs/001-swipe-food-finder/contracts/places-api-proxy.md](./specs/001-swipe-food-finder/contracts/places-api-proxy.md)
- 구현 태스크: [specs/001-swipe-food-finder/tasks.md](./specs/001-swipe-food-finder/tasks.md)

## 로컬 실행 방법

### 1. 백엔드 (`http://localhost:8080`)

```powershell
# 옵션 A: Docker PostgreSQL 기동 후 실행
docker compose up -d postgres
cd backend
.\gradlew.bat bootRun

# 옵션 B: Docker 없이 인메모리 DB 시드 모드로 즉시 실행
cd backend
.\gradlew.bat bootRun --args="--spring.profiles.active=local-mem"
```

실제 Google Places API (New) 데이터를 연동할 경우 `.env.example`을 저장소 루트의 `.env`로 복사하고 `GOOGLE_PLACES_API_KEY`에 발급받은 키를 넣습니다. 백엔드가 시작할 때 이 파일을 읽으며, 셸 환경변수 `$env:GOOGLE_PLACES_API_KEY`로 넣어도 됩니다. 키가 설정되면 DB에 남아 있던 시드 식당과, 날짜별 영업시간 없이 저장된 이전 버전의 수집분은 시작할 때 삭제되고 다음 조회에서 다시 수집됩니다.

Google 장소 검색은 한 번에 20곳까지만 돌려주므로 주변을 구역으로 나눠 조회합니다. 처음 여는 위치, 도보 반경, 음식 카테고리마다 검색을 2회 호출하고, 남은 카드가 3장 이하가 되면 가장 가까운 다음 구역을 2회 호출로 이어서 조회합니다. 사진은 별도로 호출합니다. 한 번 조회한 구역은 최대 7일 동안 저장된 결과를 사용합니다. Google Cloud 콘솔의 하루 할당량을 넘기면 그날은 새 구역을 조회하지 못하고 저장된 식당만 표시됩니다.

백엔드 테스트(`.\gradlew.bat test`)는 `.env`에 키가 있어도 항상 시드 모드로 실행되어 Google을 호출하지 않습니다.

### 2. 프론트엔드 (`http://localhost:5173`)

```powershell
cd frontend
pnpm install
pnpm dev
```
