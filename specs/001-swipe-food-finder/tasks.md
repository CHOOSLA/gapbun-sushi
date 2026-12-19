---
description: "Task list for 갑분스시 - 도쿄 내 위치 기반 즉결 스와이프 식당 선택 (Solo MVP)"
---

# Tasks: 갑분스시 - 도쿄 내 위치 기반 즉결 스와이프 식당 선택 (Solo MVP)

**Input**: Design documents from `/specs/001-swipe-food-finder/`

**Prerequisites**: [plan.md](./plan.md), [spec.md](./spec.md), [research.md](./research.md), [data-model.md](./data-model.md), [contracts/places-api-proxy.md](./contracts/places-api-proxy.md)

**Tests**: 헌장(`constitution.md`) 품질 게이트("핵심 후보 필터링 로직인 영업 중 판별, 마감 임박 경고, 품질 하한선 컷, 거리 계산은 단위 테스트로 검증되어야 한다")에 따라 핵심 도메인 및 상태 머신 단위 테스트 태스크를 포함한다.

**Organization**: Tasks are grouped by user story (`US1` P1 -> `US2` P2 -> `US3` P3) to enable independent implementation and testing of each increment.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: Can run in parallel (different files, no dependencies on incomplete tasks)
- **[Story]**: Which user story this task belongs to (`[US1]`, `[US2]`, `[US3]`)
- Exact repository-relative file paths are included in every task

## Path Conventions

- **Root infrastructure**: `docker-compose.yml`, `.gitignore`, `.dockerignore`, `.env.example`
- **Backend (Spring Boot 3.5 / Java 17+)**: `backend/src/main/java/com/gapbunsushi/api/`, `backend/src/test/java/com/gapbunsushi/api/`
- **Frontend (Vite + React 19 + TypeScript FSD-Lite)**: `frontend/src/`, `frontend/tests/`

---

## Phase 1: Setup (Shared Infrastructure)

**Purpose**: Monorepo initialization for `backend/` (Spring Boot + PostgreSQL + Caffeine) and `frontend/` (Vite + React + Tailwind v4)

- [X] T001 Create root `.gitignore`, `.dockerignore`, `.env.example`, and PostgreSQL 16 service configuration in `docker-compose.yml`
- [X] T002 [P] Initialize Spring Boot 3.5 (Java 17+, Gradle Kotlin DSL, Wrapper) with Web, Data JPA, Validation, Cache, Caffeine, PostgreSQL, and H2 dependencies in `backend/build.gradle.kts`, `backend/settings.gradle.kts`, and `backend/gradle.properties`
- [X] T003 [P] Initialize Vite 6 + React 19 + TypeScript (Strict) + Tailwind CSS v4 + `motion` + `zustand` + `zod` + `lucide-react` + Vitest project with `/api/v1` dev proxy in `frontend/package.json`, `frontend/pnpm-workspace.yaml`, `frontend/tsconfig.json`, and `frontend/vite.config.ts`
- [X] T004 [P] Configure PostgreSQL default datasource, `local-mem` in-memory profile, Caffeine TTLs, and `app.places` settings in `backend/src/main/resources/application.yml`
- [X] T005 [P] Configure mobile-first `100dvh` touch-locked viewport, Pretendard typography, editorial light theme tokens, and PWA metadata in `frontend/index.html`, `frontend/public/manifest.webmanifest`, and `frontend/src/app/styles.css`

---

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: Spatial persistence, `Asia/Tokyo` local opening-hours evaluator, Tokyo hub seed warmer, and shared data contracts required before any user story

**CRITICAL**: No user story work can begin until this phase is complete

- [X] T006 [P] Define backend domain models `FoodMood` (`data-model.md` Section 4.1 `FoodMood`), `WalkingRadiusStep` (`data-model.md` Section 4.2 `WalkingRadiusStep`), `TokyoPreset` (`data-model.md` Section 4.3 `TokyoPreset`), `OpeningPeriod` (`data-model.md` Section 2 `OpeningPeriod`), and `CachedRestaurantRecord` in `backend/src/main/java/com/gapbunsushi/api/domain/model/`
- [X] T007 [P] Implement JPA entities `RestaurantEntity` (citing `data-model.md` `RestaurantEntity.place_id`, `RestaurantEntity.name_ko`, `RestaurantEntity.name_local`, `RestaurantEntity.category`, `RestaurantEntity.lat`, `RestaurantEntity.lng`, `RestaurantEntity.rating`, `RestaurantEntity.user_rating_count`, `RestaurantEntity.price_label`, `RestaurantEntity.short_address`, `RestaurantEntity.photo_refs_json`, `RestaurantEntity.opening_periods_json`, `RestaurantEntity.last_known_open_now`, `RestaurantEntity.last_synced_at`) and `SyncedGridCellEntity` (citing `data-model.md` `SyncedGridCellEntity.grid_key`, `SyncedGridCellEntity.synced_at`, `SyncedGridCellEntity.expires_at`) with `(lat, lng)` and `(category)` indexes in `backend/src/main/java/com/gapbunsushi/api/domain/entity/`
- [X] T008 Create `RestaurantRepository` (B-Tree bounding-box query `findWithinBoundingBox`) and `SyncedGridCellRepository` in `backend/src/main/java/com/gapbunsushi/api/domain/repository/`
- [X] T009 [P] Configure Caffeine cache beans (`gridCandidatesCache` 5m TTL, `photoUriCache` 24h TTL per `data-model.md` Section 1.3), CORS config, and Google Places `RestClient` bean in `backend/src/main/java/com/gapbunsushi/api/config/AppInfrastructureConfig.java`
- [X] T010 [P] Implement `GeoCalculator` (Haversine meters, walking minutes per `data-model.md` `RestaurantCandidate.walkingMinutes`, rectangular bounding box, 3-decimal grid key), `RestaurantJsonCodec`, and `TokyoOpeningHoursEvaluator` (`Asia/Tokyo` circular weekly minute offset, break-time exclusion, 40-min `isClosingSoon` per `data-model.md` Section 2) in `backend/src/main/java/com/gapbunsushi/api/domain/service/`
- [X] T011 [P] Write JUnit 5 unit tests for `TokyoOpeningHoursEvaluatorTest` (lunch/dinner break-time exclusion, overnight 18:00-02:00 hours, 40-min closing-soon threshold) and `GeoCalculatorTest` in `backend/src/test/java/com/gapbunsushi/api/domain/service/`
- [X] T012 Implement `TokyoSeedDataInitializer` to pre-warm curated Tokyo restaurants across the 6 major hubs into the database when no live API key is set in `backend/src/main/java/com/gapbunsushi/api/infra/seed/TokyoSeedDataInitializer.java`
- [X] T013 [P] Define frontend Zod schemas and TypeScript types for `RestaurantCandidate` (citing `data-model.md` `RestaurantCandidate.id`, `RestaurantCandidate.name`, `RestaurantCandidate.localName`, `RestaurantCandidate.category`, `RestaurantCandidate.categoryLabel`, `RestaurantCandidate.location`, `RestaurantCandidate.distanceMeters`, `RestaurantCandidate.walkingMinutes`, `RestaurantCandidate.photos`, `RestaurantCandidate.rating`, `RestaurantCandidate.userRatingCount`, `RestaurantCandidate.priceLabel`, `RestaurantCandidate.isOpenNow`, `RestaurantCandidate.closesAtIso`, `RestaurantCandidate.closesAtLabel`, `RestaurantCandidate.isClosingSoon`, `RestaurantCandidate.googleMapsDirectionsUrl`, `RestaurantCandidate.shortAddress`), `FoodMoodId`, `WalkingRadiusStep`, and `TokyoPreset` without emojis or middle dots in `frontend/src/entities/restaurant/model/schema.ts`

**Checkpoint**: Foundation ready - PostgreSQL/H2 schema, Caffeine snapshot caches, `Asia/Tokyo` opening-hours engine, seed warmer, and frontend Zod contracts are verified

---

## Phase 3: User Story 1 - 내 주변 영업 중 식당 사진 카드 스와이프 결정 및 도보 길찾기 연결 (Priority: P1) [MVP]

**Goal**: 도쿄 좌표 기준으로 지금 당장 영업 중인 도보권 식당 카드를 20ms 이내 캐시 또는 Read-Through 외부 수집으로 조회해 사진, 도보 시간, 카테고리만 보고 좌우 스와이프로 즉시 확정하고 원탭 도보 길찾기로 연결한다.

**Independent Test**: 도쿄 내 좌표(예: 신주쿠 `35.6896, 139.7006`)로 진입 시 검색창과 리뷰 본문 없이 현재 영업 중 식당 사진 카드가 표시되고, 좌측 패스 시 다음 카드 전환, 우측 선택 시 일본어 현지 상호명과 도보 길찾기 시작 동작이 정상 작동함을 독립적으로 검증할 수 있다.

### Tests for User Story 1

- [X] T014 [P] [US1] Write MockMvc contract and filtering test `CandidateControllerTest` verifying `GET /api/v1/candidates` excludes closed/no-photo/out-of-radius places and serves hot cached responses in 20ms or less in `backend/src/test/java/com/gapbunsushi/api/web/controller/CandidateControllerTest.java`

### Implementation for User Story 1

- [X] T015 [P] [US1] Create REST DTO records `CandidateItemDto`, `CandidateResponse`, and `ErrorResponse` plus `@RestControllerAdvice` validation handler per `contracts/places-api-proxy.md` Section 1 in `backend/src/main/java/com/gapbunsushi/api/web/dto/` and `backend/src/main/java/com/gapbunsushi/api/web/GlobalExceptionHandler.java`
- [X] T016 [P] [US1] Implement `GooglePlacesClient` supporting `places:searchNearby` (`mood=all`), `places:searchText` (`openNow: true` + `locationRestriction.rectangle` for specific moods), and `places.photos.getMedia` (`skipHttpRedirect=true`, `maxWidthPx=720`) with minimal `X-Goog-FieldMask` in `backend/src/main/java/com/gapbunsushi/api/infra/google/GooglePlacesClient.java`
- [X] T017 [US1] Implement `CandidateService` orchestrating 3-tier Read-Through (`gridCandidatesCache` -> PostgreSQL bounding box + `TokyoOpeningHoursEvaluator` -> `GooglePlacesClient` upsert), enforcing `data-model.md` `RestaurantCandidate.rating`, `RestaurantCandidate.userRatingCount`, `RestaurantCandidate.photos`, `RestaurantCandidate.isOpenNow`, `RestaurantCandidate.distanceMeters`, and `RestaurantCandidate.googleMapsDirectionsUrl` rules in `backend/src/main/java/com/gapbunsushi/api/domain/service/CandidateService.java`
- [X] T018 [P] [US1] Implement `CandidateController` (`GET /api/v1/candidates`) and `PhotoProxyController` (`GET /api/v1/photos` with `^places/[A-Za-z0-9_-]+/photos/[A-Za-z0-9_-]+$` validation, `photoUriCache` lookup, and 24h `Cache-Control` `302` redirect) in `backend/src/main/java/com/gapbunsushi/api/web/controller/`
- [X] T019 [P] [US1] Implement `fetchCandidates` API client with Zod response parsing and next-2-cards background image preloader in `frontend/src/entities/restaurant/api/candidatesApi.ts` and `frontend/src/shared/lib/preloadImages.ts`
- [X] T020 [US1] Implement `useSwipeStore` Zustand state machine (`phase`, `context`, `deck`, `dismissedIds`, `selectedCandidate`, `dataMode` per `data-model.md` Section 5 `SwipeSessionState`) supporting `loadDeck`, `swipeLeft`, `swipeRight`, and `continueSwiping` in `frontend/src/features/swipe-deck/model/useSwipeStore.ts`
- [X] T021 [P] [US1] Build editorial minimal `RestaurantCard` UI component (up to 3-photo tap switcher, text-only Korean category badge, tabular walking minutes and meters, price label, 40-min closing-soon badge, zero emojis and zero review text) in `frontend/src/entities/restaurant/ui/RestaurantCard.tsx`
- [X] T022 [US1] Build `SwipeDeck` (`motion` pointer drag physics, velocity/offset threshold, restrained typographic `PASS`/`SELECT` stamp feedback, thumb-zone action bar) and native `<dialog>` `MatchOverlay` (confirmed summary, local Japanese name `localName`, walking directions CTA, and return-to-deck button) in `frontend/src/features/swipe-deck/ui/SwipeDeck.tsx` and `frontend/src/features/swipe-deck/ui/MatchOverlay.tsx`
- [X] T023 [US1] Assemble initial P1 swipe-to-directions screen flow in `frontend/src/app/App.tsx` and `frontend/src/main.tsx`

**Checkpoint**: User Story 1 (MVP) is complete and independently runnable end-to-end

---

## Phase 4: User Story 2 - 직전 패스 되돌리기 및 음식 종류와 도보 반경 전환 (Priority: P2)

**Goal**: 실수로 왼쪽으로 넘긴 직전 카드를 원탭으로 복원(Undo)하고, 상단 텍스트 전용 음식 카테고리 칩(7종)과 도보 반경 토글(5분, 10분, 15분) 및 후보 소진 시 확장 액션을 제공한다.

**Independent Test**: 카드를 패스한 직후 되돌리기 탭 시 직전 카드가 최상단에 복원되고, 상단 `라멘/면` 또는 `스시/해산물` 칩이나 `도보 5분` 토글 탭 시 추가 확인 버튼 없이 해당 조건의 카드 덱으로 즉시 갱신됨을 검증할 수 있다.

### Tests for User Story 2

- [X] T024 [P] [US2] Write Vitest unit tests for `useSwipeStore` (`passedStack` LIFO Undo restoration, duplicate prevention via `dismissedIds`, empty-deck replay) in `frontend/tests/swipe-store.test.ts`

### Implementation for User Story 2

- [X] T025 [US2] Extend `useSwipeStore` with `passedStack` (`data-model.md` Section 5 `SwipeSessionState.passedStack`), `undoLastPass()`, `setMood()`, `setRadiusStep()`, `reloadWithRelaxedQuality()`, and `replayPassedCards()` in `frontend/src/features/swipe-deck/model/useSwipeStore.ts`
- [X] T026 [P] [US2] Build text-only editorial `MoodRadiusBar` component (`전체`, `라멘/면`, `스시/해산물`, `돈카츠/튀김`, `야키니쿠/육류`, `덮밥/정식`, `이자카야`) and `5분 / 10분 / 15분` radius switcher in `frontend/src/features/mood-filter/ui/MoodRadiusBar.tsx`
- [X] T027 [P] [US2] Build `EmptyDeckState` component with factual status copy and one-tap radius expansion, mood reset, relaxed quality retry, and last-card Undo in `frontend/src/features/swipe-deck/ui/EmptyDeckState.tsx`
- [X] T028 [US2] Wire Undo button into `SwipeDeck` thumb-zone controls and integrate `MoodRadiusBar` and `EmptyDeckState` into `frontend/src/app/App.tsx`

**Checkpoint**: User Stories 1 and 2 work together with 1-tap Undo, mood chips, and empty-deck recovery

---

## Phase 5: User Story 3 - 위치 권한 거부 및 출국 전 탐색을 위한 도쿄 거점 프리셋 폴백 (Priority: P3)

**Goal**: GPS 권한 거부, 5초 타임아웃, 또는 도쿄 권역 외부(한국 등) 접속 시 오류 화면 대신 6대 도쿄 여행 거점(신주쿠역, 시부야역, 긴자역, 도쿄역, 아사쿠사, 아키하바라역) 선택 모달을 노출해 원탭으로 동일한 스와이프 경험을 제공한다.

**Independent Test**: 브라우저 위치 권한을 차단하거나 한국 GPS 좌표에서 접속했을 때 6대 도쿄 거점 선택 창이 자동 노출되고, 거점 선택 즉시 해당 역 주변 영업 중 식당 덱이 로드됨을 독립적으로 검증할 수 있다.

### Implementation for User Story 3

- [X] T029 [P] [US3] Implement `PresetController` (`GET /api/v1/presets`) returning the 6 Tokyo travel hubs without middle dots per `contracts/places-api-proxy.md` Section 3 in `backend/src/main/java/com/gapbunsushi/api/web/controller/PresetController.java`
- [X] T030 [P] [US3] Implement fast cached geolocation detector (`maximumAge: 120000`, 5,000ms timeout) and Tokyo bounding-box validator (`lat 35.50..35.85`, `lng 139.50..139.95` per `data-model.md` Section 4.3) with unit tests in `frontend/src/features/location-context/model/useTokyoLocation.ts` and `frontend/tests/tokyo-location.test.ts`
- [X] T031 [US3] Build native `<dialog>` `PresetPickerSheet` with dry factual status notice, 6 one-tap Tokyo hub buttons, and GPS retry action in `frontend/src/features/location-context/ui/PresetPickerSheet.tsx`
- [X] T032 [US3] Connect automatic `preset_required` transition and header station switcher button in `frontend/src/app/App.tsx`

**Checkpoint**: All 3 user stories (P1, P2, P3) are complete and independently verifiable both in Tokyo and pre-trip from Korea

---

## Phase 6: Polish & Cross-Cutting Concerns

**Purpose**: Editorial tone audit, security boundary verification, README documentation, and full E2E quickstart benchmark

- [X] T033 [P] Add restrained roaming network retry state, sample data mode label, and clean project documentation in `frontend/src/app/App.tsx` and `README.md`
- [X] T034 [P] Add `PhotoProxyControllerTest` verifying SSRF rejection (`400 Bad Request` on malformed `ref`) and `Cache-Control` headers in `backend/src/test/java/com/gapbunsushi/api/web/controller/PhotoProxyControllerTest.java`
- [X] T035 Execute end-to-end validation per `specs/001-swipe-food-finder/quickstart.md` (`gradlew test`, `pnpm typecheck`, `pnpm test`, production bundle secret scan, zero-emoji/zero-middle-dot source audit, and `<= 20ms` cached `/api/v1/candidates` check) in `backend/` and `frontend/`

---

## Phase 7: Live Data Corrections

**Purpose**: Fix behaviors that break constitution II, FR-002, FR-008, and FR-012 once real Google Places data is used, and keep tests off the billed API

- [X] T036 Update `spec.md`, `data-model.md`, `research.md`, `contracts/places-api-proxy.md`, and `plan.md` before implementation (temporary closures, multi-category membership, collection strategy)
- [X] T037 Evaluate `currentOpeningHours` dated periods ahead of the weekly schedule, exclude non-`OPERATIONAL` places, and expire grid cells and restaurants together at `hours_valid_until` (`data-model.md` Section 2.1) in `TokyoOpeningHoursEvaluator.java`, `GooglePlacesClient.java`, and `CandidateService.java`
- [X] T038 Collect mood searches regardless of open status with up to 2 pages via `nextPageToken` in `backend/src/main/java/com/gapbunsushi/api/infra/google/GooglePlacesClient.java`
- [X] T039 Record every mood search that returned a restaurant in `restaurant_moods` (`data-model.md` Section 1.4) so it stays in each matching deck, in `RestaurantEntity.java`, `RestaurantRepository.java`, `FoodMood.java`, and `CandidateService.java`
- [X] T040 Fetch Japanese display names with a parallel name-only `languageCode: ja` search for `RestaurantCandidate.localName` in `GooglePlacesClient.java`
- [X] T041 Remove restaurants collected without dated periods once at live startup so they are collected again, in `backend/src/main/java/com/gapbunsushi/api/infra/seed/TokyoSeedDataInitializer.java`
- [X] T042 Blank `app.places.api-key` for every backend test in `backend/src/test/resources/config/application.yml`
- [X] T043 Serialize simultaneous first lookups of the same grid cell and concurrent upserts in `CandidateService.java` so that they neither fail with a primary key conflict nor repeat upstream calls
- [X] T044 Cover T037-T043 with `TokyoOpeningHoursEvaluatorTest`, `GooglePlacesClientTest`, `FoodMoodTest`, `CandidateServiceTest`, `TokyoSeedDataInitializerTest`, and `TestKeyIsolationTest` in `backend/src/test/java/com/gapbunsushi/api/`

---

## Phase 8: Fukuoka Service Area

**Purpose**: Serve Fukuoka next to Tokyo with hubs concentrated around Tenjin, on the same candidate pipeline

- [X] T045 Update `.specify/memory/constitution.md` wording, `spec.md` (US1, US3, FR-001, FR-010, SC-005, Assumptions), `data-model.md` Sections 4.3 and 4.4, `contracts/places-api-proxy.md` Section 3, `research.md` Section 6, `plan.md`, and `quickstart.md` before implementation
- [X] T046 Replace `TokyoPreset` with `HubPreset` (adds `cityLabel`) holding the Tokyo and Fukuoka hubs in `backend/src/main/java/com/gapbunsushi/api/domain/model/HubPreset.java`
- [X] T047 Rename `TokyoSeedDataInitializer` to `SeedDataInitializer`, add Fukuoka seeds, and fill in seeds that are missing from a seed-only database in `backend/src/main/java/com/gapbunsushi/api/infra/seed/SeedDataInitializer.java`
- [X] T048 Replace the `Tokyo` fallback for missing addresses with `주소 정보 없음` in `backend/src/main/java/com/gapbunsushi/api/infra/google/GooglePlacesClient.java`
- [X] T049 [P] Replace `useTokyoLocation.ts` with `frontend/src/features/location-context/model/currentLocation.ts`, which accepts GPS positions inside either service area (`data-model.md` Section 4.4)
- [X] T050 Group hubs by city in `PresetPickerSheet.tsx` and replace Tokyo-only copy in `App.tsx`, `index.html`, and `manifest.webmanifest`
- [X] T051 Cover T046-T049 with `PresetControllerTest`, `SeedDataInitializerTest`, `GooglePlacesClientTest`, and `frontend/tests/current-location.test.ts`
- [X] T052 Let the hub sheet reopen after the browser closes it before a hub is chosen (Android back, Escape) in `useSwipeStore.ts` and `PresetPickerSheet.tsx`, covered by `frontend/tests/swipe-store.test.ts`

---

## Phase 9: Every Restaurant Nearby

**Purpose**: Make every restaurant inside the walking radius reachable in both cities while spending upstream calls only when cards run out

- [X] T053 Update `spec.md` (US1, US2, FR-002, FR-006, FR-008, FR-013, FR-014, SC-006, Assumptions), `data-model.md` Sections 1.2 to 1.5, 3, 4.1 and 5, `contracts/places-api-proxy.md` Section 1, `research.md` Sections 3 and 7, `plan.md`, and `quickstart.md` before implementation
- [X] T054 Add the `hotpot`, `western`, `asian`, and `cafe` moods and classify by Google place type lists in `backend/src/main/java/com/gapbunsushi/api/domain/model/FoodMood.java`
- [X] T055 Search by place type for moods without a text query, widen the `all` search to every meal type, and report truncated results in `backend/src/main/java/com/gapbunsushi/api/infra/google/GooglePlacesClient.java`
- [X] T056 Add `SearchTile` and `SearchAreaPlanner` (`data-model.md` Section 1.5) in `backend/src/main/java/com/gapbunsushi/api/domain/service/` and the `truncated` column in `SyncedGridCellEntity.java`
- [X] T057 Collect one more tile when `depth` asks for it, return `depth` and `remaining`, drop the 25 card limit, keep cafes out of `all`, and fall back to stored restaurants when the first lookup fails in `CandidateService.java`, `CandidateController.java`, and `CandidateResponse.java`
- [X] T058 [P] Add seeds and mock photos for the new moods in `SeedDataInitializer.java` and `PhotoProxyController.java`
- [X] T059 Append the next tile when 3 or fewer cards remain, wait for the user after a tile without new restaurants, keep passed restaurants out when the radius widens or the quality floor drops, and offer retry in `useSwipeStore.ts`, `EmptyDeckState.tsx`, `App.tsx`, `schema.ts`, and `candidatesApi.ts`
- [X] T060 Cover T054-T059 with `FoodMoodTest`, `GooglePlacesClientTest`, `SearchAreaPlannerTest`, `CandidateServiceTest`, `CandidateControllerTest`, `SeedDataInitializerTest`, and `frontend/tests/swipe-store.test.ts`

---

## Phase 10: Corrections From Real Google Responses

**Purpose**: Fix what the first real lookups at Tenjin Station (`all` and `hotpot`, 4 searches) showed

- [X] T061 Record the findings in `spec.md` (FR-012), `data-model.md` Sections 1.1 and 3, and `research.md` Sections 3 and 7 before implementation
- [X] T062 Read the Japanese name when the display name gives no genre, put hot pot words before `すき焼き`, and add the spellings Google returns in `backend/src/main/java/com/gapbunsushi/api/domain/model/FoodMood.java` and `GooglePlacesClient.java`
- [X] T063 [P] Hide the local name in `frontend/src/features/swipe-deck/ui/MatchOverlay.tsx` when no Japanese name was received
- [X] T064 Cover T062 and T063 with `FoodMoodTest`, `GooglePlacesClientTest`, and `frontend/tests/match-overlay.test.tsx`

---

## Phase 11: Corrections From the Pre-Merge Review

**Purpose**: Fix edge cases found while reviewing the whole change before the pull request

- [X] T065 Record the rules in `data-model.md` Sections 1.1, 1.3, 1.4, and 2.1 and `contracts/places-api-proxy.md` Section 1 before implementation
- [X] T066 Use the `date` Google sends with each opening time in `GooglePlacesClient.java`, so that a request crossing midnight in Japan does not shift a period by a week
- [X] T067 Add the requested position to the `gridCandidatesCache` key in `CandidateService.java`, so that a neighbour in the same grid cell sees the restaurants and tiles at the edge of their own radius
- [X] T068 Share one collection, including its failure, between simultaneous requests for the same area and stop unrelated areas from waiting on each other in `CandidateService.java`
- [X] T069 Keep a place whose primary type is ramen, sushi, tonkatsu, or yakiniku out of the other three decks, and let a place that changed from a cafe to a restaurant into the `all` deck, in `FoodMood.java`, `GooglePlacesClient.java`, `RestaurantEntity.java`, and `CandidateService.java`
- [X] T070 Cover T066-T069 with `GooglePlacesClientTest`, `CandidateServiceTest`, and `FoodMoodTest`

---

## Dependencies & Execution Order

### Phase Dependencies

- **Phase 1 (Setup)**: Starts immediately (`T002`-`T005` parallel after `T001`).
- **Phase 2 (Foundational)**: Depends on Phase 1 - BLOCKS all user stories until DB entities, `TokyoOpeningHoursEvaluator`, seed warmer, and frontend Zod contracts are ready.
- **Phase 3 (US1 - P1 MVP)**: Depends on Phase 2 - delivers core swipe-to-directions flow.
- **Phase 4 (US2 - P2 Undo & Filters)**: Depends on Phase 2 and extends `useSwipeStore` and `App.tsx` from US1 (`T024`, `T026`, `T027` can run in parallel).
- **Phase 5 (US3 - P3 Tokyo Hub Presets)**: `T029` and `T030` can run in parallel right after Phase 2; `T031`-`T032` integrate into `App.tsx`.
- **Phase 6 (Polish)**: Runs after US1-US3 complete.
- **Phase 7 (Live Data Corrections)**: Runs after Phase 6; `T036` first, then `T037`-`T043`, with `T044` written alongside each fix.
- **Phase 8 (Fukuoka Service Area)**: Runs after Phase 7; `T045` first, then `T046`-`T050` and `T052`, with `T051` written alongside.
- **Phase 9 (Every Restaurant Nearby)**: Runs after Phase 8; `T053` first, then `T054`-`T057` in order, `T058` and `T059` once the response contract is in place, with `T060` written alongside.
- **Phase 10 (Corrections From Real Google Responses)**: Runs after Phase 9; `T061` first, then `T062` and `T063` in parallel, with `T064` written alongside.
- **Phase 11 (Corrections From the Pre-Merge Review)**: Runs after Phase 10; `T065` first, then `T066`-`T069`, with `T070` written alongside.
