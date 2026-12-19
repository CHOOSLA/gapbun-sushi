# Implementation Plan: 갑분스시 - 도쿄와 후쿠오카 위치 기반 즉결 스와이프 식당 선택 (Solo MVP)

**Branch**: `001-swipe-food-finder` | **Date**: 2026-12-09 | **Spec**: [spec.md](./spec.md)

**Input**: Feature specification from `/specs/001-swipe-food-finder/spec.md`

## Summary

도쿄와 후쿠오카 현지에서 배고픈 여행자가 검색이나 리뷰 비교 없이 현재 위치 기반으로 지금 당장 열려 있는 도보권 식당을 음식 사진, 도보 소요 시간, 한국어 카테고리만 보고 스와이프로 즉결한 뒤 외부 지도 도보 길찾기로 연결하는 모바일 웹 서비스 갑분스시를 구현한다.  
해외 로밍 환경에서의 외부 API 왕복 지연과 필터 전환 대기 시간을 줄이기 위해 백엔드를 Spring Boot 3.5 (Java 17+) + PostgreSQL + Caffeine 인메모리 캐시 상시 서버로 구성하고, `Asia/Tokyo` 로컬 영업시간 판별 엔진으로 캐시 히트 시 20ms 이내에 영업 중 후보를 응답한다. 프론트엔드는 Vite + React + TypeScript SPA/PWA (FSD-Lite)로 구성하며, 헌장 VI에 따라 이모지와 중간점, 다크 네온 생성형 스타일을 배제한 라이트 무채색 에디토리얼 UI로 설계한다.

## Technical Context

**Language/Version**: Frontend - TypeScript 5.8 (Strict), Node.js 20+ | Backend - Java 17+, Spring Boot 3.5 (Gradle Kotlin DSL)  

**Primary Dependencies**:
- **Frontend (`frontend/`)**: Vite 6, React 19, Tailwind CSS v4, `motion` (60fps 스와이프 물리 엔진), `zustand` (스와이프 큐 및 되돌리기 상태 머신), `zod` (API 응답 런타임 스키마 검증), `lucide-react` (단색 선형 아이콘)
- **Backend (`backend/`)**: Spring Web (`RestClient`), Spring Data JPA, Spring Cache + Caffeine (`gridCandidatesCache`, `photoUriCache`), PostgreSQL JDBC Driver, H2 (`local-mem` 테스트 및 무컨테이너 실행 프로필), Jackson, Bean Validation  

**Storage**: PostgreSQL 16 (`docker-compose.yml` 제공 - `restaurants`, `restaurant_moods`, `synced_grid_cells` 테이블 및 `(lat, lng)` 복합 B-Tree 바운딩 박스 인덱스) + Caffeine 인메모리 불변 스냅샷 캐시  

**Testing**:
- **Backend**: JUnit 5 + AssertJ + Spring MockMvc (`TokyoOpeningHoursEvaluatorTest`, `GeoCalculatorTest`, `FoodMoodTest`, `SearchAreaPlannerTest`, `CandidateServiceTest`, `GooglePlacesClientTest`, `SeedDataInitializerTest`, `TestKeyIsolationTest`, `CandidateControllerTest`, `PresetControllerTest`, `PhotoProxyControllerTest`). 모든 백엔드 테스트는 `src/test/resources/config/application.yml`로 API 키를 비운 채 실행한다
- **Frontend**: Vitest (`swipe-store.test.ts`, `current-location.test.ts`, `match-overlay.test.tsx`)  

**Target Platform**: 모바일 웹 브라우저 우선 (iOS Safari, Android Chrome - `100dvh` 터치 잠금 뷰포트 및 PWA 매니페스트) + Linux/Docker 서버 (Spring Boot 및 PostgreSQL)  

**Project Type**: Full-stack Web Application Monorepo (`frontend/` + `backend/`)  

**Performance Goals**:
- 핫 캐시 히트 상권 기준 Spring Boot 서버 후보 조회 응답 20ms 이하
- OS 캐시 GPS(`maximumAge: 120s`) 결합 시 위치 확정 후 첫 스와이프 카드 노출 1~2초 이내 (SC-001 목표 3초 이내 충족)
- 카드 드래그 전환 60fps 유지 및 다음 카드 이미지 백그라운드 선로딩  

**Constraints**: 프론트엔드 번들 내 `GOOGLE_PLACES_API_KEY` 노출 0건(헌장 IV), 카드 내 리뷰 본문 및 검색창 노출 0건(헌장 I), 브레이크 타임 및 영업 종료 매장 노출 0건(헌장 II), UI와 문서 및 커밋 전반 이모지와 중간점 0건(헌장 VI), API 키 미설정 환경에서도 도쿄와 후쿠오카 거점 시드 데이터로 전체 기능 구동 가능  

**Scale/Scope**: 솔로 여행자 즉결 MVP (`frontend/` 단일 스와이프 앱 + `backend/` Read-Through 공간 캐시 API 서버 + 루트 `docker-compose.yml`)

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-checked after Phase 1 design.*

| Constitution Principle | Pre-Design Gate | Post-Design Verification |
|------------------------|-----------------|--------------------------|
| **I. Zero-Search Instant Decision** | PASS | 프론트엔드 UI 및 백엔드 DTO(`CandidateResponse`) 전체에서 리뷰 텍스트와 검색 입력 인터페이스를 배제함. |
| **II. Pre-Filtered Fail-Safe Candidates** | PASS | `TokyoOpeningHoursEvaluator`가 `Asia/Tokyo` 현재 시각 기준으로 브레이크 타임, 영업 종료, 임시 휴무 매장을 실시간 제외하고 사진 1장 이상, 반경 이내, 품질 하한 통과 후보만 반환함. |
| **III. One-Thumb Mobile-First Ergonomics** | PASS | Vite 경량 SPA와 `100dvh` 고정 레이아웃 하단 엄지 조작 영역 액션 바(`패스 / 되돌리기 / 선택`) 및 `motion` 제스처를 결합함. |
| **IV. Server-Boundary Secret & Cost Protection** | PASS | `GOOGLE_PLACES_API_KEY`는 Spring Boot 환경변수에만 존재하며, PostgreSQL `synced_grid_cells`(최대 7일 TTL)와 Caffeine `photoUriCache`(24시간 TTL), SSRF 정규식 검증을 적용함. 카드가 모자랄 때만 구역을 하나씩 이어서 조회하고 수집한 구역은 다시 조회하지 않음. |
| **V. Spec-First & Deterministic Data Contracts** | PASS | 백엔드 Record DTO와 프론트엔드 Zod 스키마가 `contracts/places-api-proxy.md` 계약을 양방향 검증함. |
| **VI. Editorial Restraint & Anti-AI Aesthetics** | PASS | 이모지와 중간점을 스키마, 카테고리 라벨, UI 컴포넌트, 문서 전반에서 제거하고 오프화이트 배경과 잉크 블랙 타이포그래피 기반의 절제된 에디토리얼 UI로 설계함. |

## Project Structure

### Documentation (this feature)

```text
specs/001-swipe-food-finder/
├── plan.md              # 구현 계획서
├── research.md          # Phase 0 기술 조사 및 캐싱 전략
├── data-model.md        # Phase 1 PostgreSQL 스키마, 영업시간 규칙, DTO
├── quickstart.md        # Phase 1 Docker + Spring Boot + Vite 실행 및 검증 가이드
├── contracts/
│   └── places-api-proxy.md # Phase 1 Spring Boot REST API (/api/v1/*) 계약
└── tasks.md             # Phase 2 구현 태스크 목록 (/speckit-tasks 단계)
```

### Source Code (repository root)

```text
docker-compose.yml                  # PostgreSQL 16 컨테이너 정의

backend/                            # Spring Boot 3.5 (Java 17+, Gradle)
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
├── gradlew / gradlew.bat
└── src/
    ├── main/
    │   ├── java/com/gapbunsushi/api/
    │   │   ├── GapbunSushiApplication.java
    │   │   ├── config/             # AppInfrastructureConfig (Caffeine, CORS, RestClient)
    │   │   ├── domain/
    │   │   │   ├── entity/         # RestaurantEntity, SyncedGridCellEntity
    │   │   │   ├── model/          # FoodMood, OpeningPeriod, DatedOpeningPeriod, HubPreset, CachedRestaurantRecord, CandidateSnapshot
    │   │   │   ├── repository/     # RestaurantRepository, SyncedGridCellRepository
    │   │   │   └── service/        # TokyoOpeningHoursEvaluator, GeoCalculator, SearchTile, SearchAreaPlanner, CandidateService
    │   │   ├── infra/
    │   │   │   ├── google/         # GooglePlacesClient, UpstreamPlacesException
    │   │   │   └── seed/           # SeedDataInitializer
    │   │   └── web/
    │   │       ├── GlobalExceptionHandler.java
    │   │       ├── controller/     # CandidateController, PhotoProxyController, PresetController
    │   │       └── dto/            # CandidateResponse, CandidateItemDto, ErrorResponse
    │   └── resources/
    │       └── application.yml
    └── test/
        ├── java/com/gapbunsushi/api/
        │   ├── config/             # TestKeyIsolationTest
        │   ├── domain/model/       # FoodMoodTest
        │   ├── domain/service/     # TokyoOpeningHoursEvaluatorTest, GeoCalculatorTest, SearchAreaPlannerTest, CandidateServiceTest
        │   ├── infra/google/       # GooglePlacesClientTest
        │   ├── infra/seed/         # SeedDataInitializerTest
        │   └── web/controller/     # CandidateControllerTest, PresetControllerTest, PhotoProxyControllerTest
        └── resources/config/       # application.yml (테스트에서 API 키를 비움)

frontend/                           # Vite + React 19 + TypeScript (FSD-Lite SPA/PWA)
├── index.html
├── package.json
├── pnpm-workspace.yaml
├── tsconfig.json
├── vite.config.ts
├── public/
│   └── manifest.webmanifest
├── src/
│   ├── main.tsx
│   ├── vite-env.d.ts
│   ├── app/
│   │   ├── App.tsx                 # 단일 스와이프 뷰포트 진입점
│   │   └── styles.css              # Tailwind v4, 에디토리얼 토큰, 100dvh 터치 잠금
│   ├── entities/
│   │   └── restaurant/
│   │       ├── api/                # candidatesApi.ts
│   │       ├── model/              # schema.ts (Zod 계약 및 카테고리 메타)
│   │       └── ui/                 # RestaurantCard.tsx
│   ├── features/
│   │   ├── location-context/       # currentLocation.ts, PresetPickerSheet.tsx
│   │   ├── mood-filter/            # MoodRadiusBar.tsx
│   │   └── swipe-deck/             # useSwipeStore.ts, SwipeDeck.tsx, MatchOverlay.tsx, EmptyDeckState.tsx
│   └── shared/
│       └── lib/                    # preloadImages.ts
└── tests/
    ├── swipe-store.test.ts
    ├── match-overlay.test.tsx
    └── current-location.test.ts
```

**Structure Decision**: Spec Kit의 멀티 티어 웹 애플리케이션 구조(`backend/` + `frontend/` + 루트 `docker-compose.yml`)를 채택했다. 백엔드는 도메인 서비스(`TokyoOpeningHoursEvaluator`, `CandidateService`)와 외부 인프라(`GooglePlacesClient`)를 분리하여 외부 API 장애나 키 미설정 상태에서도 로컬 DB와 캐시만으로 독립 검증이 가능하고, 프론트엔드는 FSD-Lite 계층으로 모바일 터치 인터페이스에 집중한다.

## Complexity Tracking

헌장 위반 사항 없음 (0 violations).
