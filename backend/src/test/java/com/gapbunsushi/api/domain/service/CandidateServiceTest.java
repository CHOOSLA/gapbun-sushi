package com.gapbunsushi.api.domain.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.gapbunsushi.api.config.AppInfrastructureConfig;
import com.gapbunsushi.api.domain.model.CandidateSnapshot;
import com.gapbunsushi.api.domain.model.DatedOpeningPeriod;
import com.gapbunsushi.api.domain.model.FoodMood;
import com.gapbunsushi.api.domain.model.OpeningPeriod;
import com.gapbunsushi.api.domain.repository.RestaurantRepository;
import com.gapbunsushi.api.domain.repository.SyncedGridCellRepository;
import com.gapbunsushi.api.infra.google.GooglePlacesClient;
import com.gapbunsushi.api.infra.google.GooglePlacesClient.NormalizedUpstreamPlace;
import com.gapbunsushi.api.infra.google.GooglePlacesClient.UpstreamPlaces;
import com.gapbunsushi.api.infra.google.UpstreamPlacesException;
import com.gapbunsushi.api.web.dto.CandidateItemDto;
import com.gapbunsushi.api.web.dto.CandidateResponse;
import com.github.benmanes.caffeine.cache.Cache;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 실데이터 모드의 수집과 재사용 규칙을 검증한다. 운영과 같은 트랜잭션 범위로 실행한다. */
@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@ImportAutoConfiguration(JacksonAutoConfiguration.class)
@Import({
        AppInfrastructureConfig.class, CandidateService.class, GeoCalculator.class, SearchAreaPlanner.class,
        TokyoOpeningHoursEvaluator.class, RestaurantJsonCodec.class
})
class CandidateServiceTest {

    private static final double LAT = 35.6896;
    private static final double LNG = 139.7006;

    @MockitoBean
    private GooglePlacesClient googlePlacesClient;

    @MockitoBean
    private Clock clock;

    @Autowired
    private CandidateService candidateService;

    @Autowired
    private RestaurantRepository restaurantRepository;

    @Autowired
    private SyncedGridCellRepository syncedGridCellRepository;

    @Autowired
    private Cache<String, CandidateSnapshot> gridCandidatesCache;

    @BeforeEach
    void setUp() {
        restaurantRepository.deleteAll();
        syncedGridCellRepository.deleteAll();
        gridCandidatesCache.invalidateAll();
        when(googlePlacesClient.isConfigured()).thenReturn(true);
        setTokyoTime("2026-12-19T12:00");
    }

    @Test
    void hidesRestaurantOnTemporaryClosureDayAndShowsItWhenItReopens() {
        givenUpstream(FoodMood.ALL, place("ramen-shop", "ramen", period("2026-12-20T11:00", "2026-12-20T22:00")));

        assertThat(search(FoodMood.ALL)).isEmpty();

        setTokyoTime("2026-12-20T12:00");
        assertThat(search(FoodMood.ALL)).extracting(CandidateItemDto::id).containsExactly("ramen-shop");
        verifyUpstreamCalls(FoodMood.ALL, 1);
    }

    @Test
    void showsRestaurantThatOpensAfterCollectionWithoutAnotherUpstreamCall() {
        givenUpstream(FoodMood.IZAKAYA, place("evening-bar", "izakaya", period("2026-12-19T17:00", "2026-12-19T23:00")));

        assertThat(search(FoodMood.IZAKAYA)).isEmpty();

        setTokyoTime("2026-12-19T18:00");
        assertThat(search(FoodMood.IZAKAYA)).extracting(CandidateItemDto::id).containsExactly("evening-bar");
        verifyUpstreamCalls(FoodMood.IZAKAYA, 1);
    }

    @Test
    void keepsRestaurantInEveryMoodDeckThatFoundIt() {
        givenUpstream(FoodMood.TONKATSU, openAllWeek("katsudon-shop", "tonkatsu", null));
        givenUpstream(FoodMood.DONBURI, openAllWeek("katsudon-shop", "donburi", null));
        givenUpstream(FoodMood.ALL, openAllWeek("katsudon-shop", "other", null));
        givenUpstream(FoodMood.RAMEN);

        search(FoodMood.TONKATSU);
        search(FoodMood.DONBURI);

        // 전체 검색이 장르를 알아내지 못해도 카테고리 검색이 정한 대표 카테고리를 유지한다
        assertThat(search(FoodMood.ALL)).extracting(CandidateItemDto::category).containsExactly("donburi");
        assertThat(search(FoodMood.TONKATSU)).extracting(CandidateItemDto::category).containsExactly("tonkatsu");
        assertThat(search(FoodMood.DONBURI)).extracting(CandidateItemDto::category).containsExactly("donburi");
        assertThat(search(FoodMood.RAMEN)).isEmpty();
    }

    @Test
    void keepsAPlaceOfAnotherDishOutOfTheDeckThatFoundIt() {
        NormalizedUpstreamPlace sushiChain = openAllWeek("sushi-chain", "sushi", null);
        givenUpstream(FoodMood.RAMEN, openAllWeek("ramen-shop", "ramen", null), sushiChain);
        givenUpstream(FoodMood.SUSHI);
        assertThat(search(FoodMood.RAMEN)).extracting(CandidateItemDto::id).contains("sushi-chain");

        // 대표 타입이 스시로 바뀌어 돌아오면 라멘 덱에서 빠지고 스시 덱에 남는다
        givenUpstream(FoodMood.RAMEN, openAllWeek("ramen-shop", "ramen", null), ofAnotherDish(sushiChain));
        setTokyoTime("2026-12-26T12:00");
        assertThat(search(FoodMood.RAMEN)).extracting(CandidateItemDto::id).containsExactly("ramen-shop");
        assertThat(search(FoodMood.SUSHI)).extracting(CandidateItemDto::id).containsExactly("sushi-chain");
    }

    @Test
    void showsAPlaceInTheMealDeckAfterItTurnsFromACafeIntoARestaurant() {
        givenUpstream(FoodMood.CAFE, openAllWeek("turned", "cafe", null));
        givenUpstream(FoodMood.ALL, openAllWeek("turned", "western", null));

        assertThat(search(FoodMood.CAFE)).extracting(CandidateItemDto::id).containsExactly("turned");
        assertThat(search(FoodMood.ALL)).extracting(CandidateItemDto::category).containsExactly("western");
    }

    @Test
    void showsRestaurantsAtTheEdgeToANeighbourInTheSameCell() {
        givenUpstream(FoodMood.ALL, openAllWeek("center", "ramen", null), movedTo(139.7099, openAllWeek("edge", "ramen", null)));

        assertThat(search(FoodMood.ALL)).extracting(CandidateItemDto::id).containsExactly("center");
        // 72m 옆에서 열면 수집 기록은 함께 쓰되, 앞 사람의 반경 밖에 있던 식당도 나와야 한다
        assertThat(candidateService.findCandidates(LAT, 139.7014, 800, FoodMood.ALL, false, 0).candidates())
                .extracting(CandidateItemDto::id).containsExactlyInAnyOrder("center", "edge");
        verifyUpstreamCalls(FoodMood.ALL, 1);
    }

    @Test
    void collectsAgainWhenOpeningHoursExpireEvenIfTheHotCacheIsWarm() {
        givenUpstream(FoodMood.ALL, openAllWeek("first-week", "ramen", null));
        assertThat(search(FoodMood.ALL)).extracting(CandidateItemDto::id).containsExactly("first-week");

        givenUpstream(FoodMood.ALL, openAllWeek("second-week", "ramen", null));
        setTokyoTime("2026-12-25T23:59");
        assertThat(search(FoodMood.ALL)).extracting(CandidateItemDto::id).containsExactly("first-week");

        setTokyoTime("2026-12-26T00:01");
        assertThat(search(FoodMood.ALL)).extracting(CandidateItemDto::id).containsExactly("second-week");

        // 주간 영업시간표로는 영업 중이어도 기한이 지난 식당은 DB 에서 다시 나오지 않는다
        setTokyoTime("2026-12-26T12:00");
        assertThat(search(FoodMood.ALL)).extracting(CandidateItemDto::id).containsExactly("second-week");
        verifyUpstreamCalls(FoodMood.ALL, 2);
    }

    @Test
    void keepsKnownJapaneseNameWhenALaterSearchDoesNotReturnIt() {
        givenUpstream(FoodMood.TONKATSU, openAllWeek("named", "tonkatsu", "とんかつ 檍"));
        givenUpstream(FoodMood.DONBURI,
                openAllWeek("named", "donburi", null), openAllWeek("unnamed", "donburi", null));

        assertThat(search(FoodMood.TONKATSU)).extracting(CandidateItemDto::localName).containsExactly("とんかつ 檍");
        assertThat(search(FoodMood.DONBURI)).extracting(CandidateItemDto::id, CandidateItemDto::localName)
                .containsExactlyInAnyOrder(
                        tuple("named", "とんかつ 檍"),
                        tuple("unnamed", "식당 unnamed")
                );
    }

    @Test
    void sharesOneUpstreamCallBetweenSimultaneousRequestsForTheSameCell() throws Exception {
        CountDownLatch collecting = new CountDownLatch(1);
        CountDownLatch finishCollecting = new CountDownLatch(1);
        when(googlePlacesClient.fetchPlaces(anyDouble(), anyDouble(), anyInt(), eq(FoodMood.ALL), any(), any()))
                .thenAnswer(invocation -> {
                    collecting.countDown();
                    finishCollecting.await(10, TimeUnit.SECONDS);
                    return new UpstreamPlaces(List.of(openAllWeek("shared", "ramen", null)), false);
                });

        FutureTask<List<CandidateItemDto>> first = new FutureTask<>(() -> search(FoodMood.ALL));
        FutureTask<List<CandidateItemDto>> second = new FutureTask<>(() -> search(FoodMood.ALL));
        new Thread(first).start();
        assertThat(collecting.await(10, TimeUnit.SECONDS)).isTrue();
        Thread waiting = new Thread(second);
        waiting.start();
        // 두 번째 요청이 첫 요청을 기다리기 시작한 뒤에 수집을 끝낸다
        awaitWaiting(waiting);
        finishCollecting.countDown();

        assertThat(first.get(10, TimeUnit.SECONDS)).extracting(CandidateItemDto::id).containsExactly("shared");
        assertThat(second.get(10, TimeUnit.SECONDS)).extracting(CandidateItemDto::id).containsExactly("shared");
        verifyUpstreamCalls(FoodMood.ALL, 1);
    }

    @Test
    void sharesTheFailureBetweenSimultaneousRequestsForTheSameCell() throws Exception {
        CountDownLatch collecting = new CountDownLatch(1);
        CountDownLatch failNow = new CountDownLatch(1);
        when(googlePlacesClient.fetchPlaces(anyDouble(), anyDouble(), anyInt(), eq(FoodMood.ALL), any(), any()))
                .thenAnswer(invocation -> {
                    collecting.countDown();
                    failNow.await(10, TimeUnit.SECONDS);
                    throw new UpstreamPlacesException("timeout", null);
                });

        FutureTask<List<CandidateItemDto>> first = new FutureTask<>(() -> search(FoodMood.ALL));
        FutureTask<List<CandidateItemDto>> second = new FutureTask<>(() -> search(FoodMood.ALL));
        new Thread(first).start();
        assertThat(collecting.await(10, TimeUnit.SECONDS)).isTrue();
        Thread waiting = new Thread(second);
        waiting.start();
        awaitWaiting(waiting);
        failNow.countDown();

        assertThatThrownBy(() -> first.get(10, TimeUnit.SECONDS)).hasCauseInstanceOf(UpstreamPlacesException.class);
        assertThatThrownBy(() -> second.get(10, TimeUnit.SECONDS)).hasCauseInstanceOf(UpstreamPlacesException.class);
        verifyUpstreamCalls(FoodMood.ALL, 1);
    }

    @Test
    void collectsTilesOfUnrelatedAreasAtTheSameTime() throws Exception {
        double farLat = LAT + 0.1;
        givenTruncatedUpstream(FoodMood.ALL);
        searchAtDepth(0);
        candidateService.findCandidates(farLat, LNG, 800, FoodMood.ALL, false, 0);
        CyclicBarrier bothCollecting = new CyclicBarrier(2);
        when(googlePlacesClient.fetchPlaces(anyDouble(), anyDouble(), anyInt(), eq(FoodMood.ALL), any(), any()))
                .thenAnswer(invocation -> {
                    bothCollecting.await(5, TimeUnit.SECONDS);
                    return new UpstreamPlaces(List.of(), true);
                });

        FutureTask<CandidateResponse> here = new FutureTask<>(() -> searchAtDepth(1));
        FutureTask<CandidateResponse> far = new FutureTask<>(
                () -> candidateService.findCandidates(farLat, LNG, 800, FoodMood.ALL, false, 1)
        );
        new Thread(here).start();
        new Thread(far).start();

        assertThat(here.get(20, TimeUnit.SECONDS).depth()).isEqualTo(1);
        assertThat(far.get(20, TimeUnit.SECONDS).depth()).isEqualTo(1);
    }

    @Test
    void savesTheSameNewRestaurantFromTwoMoodSearchesAtOnce() throws Exception {
        CyclicBarrier bothCollected = new CyclicBarrier(2);
        for (FoodMood mood : List.of(FoodMood.TONKATSU, FoodMood.DONBURI)) {
            when(googlePlacesClient.fetchPlaces(anyDouble(), anyDouble(), anyInt(), eq(mood), any(), any()))
                    .thenAnswer(invocation -> {
                        bothCollected.await(10, TimeUnit.SECONDS);
                        return new UpstreamPlaces(List.of(openAllWeek("katsudon-shop", mood.getId(), null)), false);
                    });
        }

        FutureTask<List<CandidateItemDto>> tonkatsu = new FutureTask<>(() -> search(FoodMood.TONKATSU));
        FutureTask<List<CandidateItemDto>> donburi = new FutureTask<>(() -> search(FoodMood.DONBURI));
        new Thread(tonkatsu).start();
        new Thread(donburi).start();

        assertThat(tonkatsu.get(20, TimeUnit.SECONDS)).extracting(CandidateItemDto::id).containsExactly("katsudon-shop");
        assertThat(donburi.get(20, TimeUnit.SECONDS)).extracting(CandidateItemDto::id).containsExactly("katsudon-shop");
    }

    @Test
    void collectsOneTileForEachAdditionalDepthAndNoneForARepeatedRequest() {
        givenTruncatedUpstream(FoodMood.ALL, openAllWeek("first", "ramen", null));
        CandidateResponse first = searchAtDepth(0);
        assertThat(first.depth()).isZero();
        assertThat(first.remaining()).isPositive();

        givenTruncatedUpstream(FoodMood.ALL, openAllWeek("second", "ramen", null));
        CandidateResponse second = searchAtDepth(1);
        assertThat(second.candidates()).extracting(CandidateItemDto::id).containsExactlyInAnyOrder("first", "second");
        assertThat(second.depth()).isEqualTo(1);
        assertThat(second.remaining()).isGreaterThan(first.remaining());
        assertThat(second.cacheHit()).isFalse();

        // 응답을 받지 못해 같은 요청을 다시 보내거나 처음부터 다시 열어도 더 호출하지 않는다
        assertThat(searchAtDepth(1).cacheHit()).isTrue();
        gridCandidatesCache.invalidateAll();
        assertThat(searchAtDepth(1).candidates()).hasSize(2);
        assertThat(searchAtDepth(0).depth()).isEqualTo(1);
        verifyUpstreamCalls(FoodMood.ALL, 2);
    }

    @Test
    void sharesOneTileBetweenSimultaneousRequestsForTheSameDepth() throws Exception {
        givenTruncatedUpstream(FoodMood.ALL);
        searchAtDepth(0);
        CountDownLatch collecting = new CountDownLatch(1);
        CountDownLatch finishCollecting = new CountDownLatch(1);
        when(googlePlacesClient.fetchPlaces(anyDouble(), anyDouble(), anyInt(), eq(FoodMood.ALL), any(), any()))
                .thenAnswer(invocation -> {
                    collecting.countDown();
                    finishCollecting.await(10, TimeUnit.SECONDS);
                    return new UpstreamPlaces(List.of(openAllWeek("next", "ramen", null)), true);
                });

        FutureTask<CandidateResponse> first = new FutureTask<>(() -> searchAtDepth(1));
        FutureTask<CandidateResponse> second = new FutureTask<>(() -> searchAtDepth(1));
        new Thread(first).start();
        assertThat(collecting.await(10, TimeUnit.SECONDS)).isTrue();
        Thread waiting = new Thread(second);
        waiting.start();
        awaitWaiting(waiting);
        finishCollecting.countDown();

        assertThat(first.get(10, TimeUnit.SECONDS).candidates()).hasSize(1);
        assertThat(second.get(10, TimeUnit.SECONDS).candidates()).hasSize(1);
        assertThat(second.get().depth()).isEqualTo(1);
        verifyUpstreamCalls(FoodMood.ALL, 2);
    }

    @Test
    void stopsWhenTheFirstSearchReturnedEverything() {
        givenUpstream(FoodMood.ALL, openAllWeek("only", "ramen", null));

        assertThat(searchAtDepth(0).remaining()).isZero();
        assertThat(searchAtDepth(5).candidates()).hasSize(1);
        verifyUpstreamCalls(FoodMood.ALL, 1);
    }

    @Test
    void tileSearchCoversTheWholeTileAroundTheUser() {
        givenTruncatedUpstream(FoodMood.ALL);
        searchAtDepth(1);

        ArgumentCaptor<Double> lat = ArgumentCaptor.forClass(Double.class);
        ArgumentCaptor<Double> lng = ArgumentCaptor.forClass(Double.class);
        ArgumentCaptor<Integer> radius = ArgumentCaptor.forClass(Integer.class);
        ArgumentCaptor<GeoCalculator.BoundingBox> box = ArgumentCaptor.forClass(GeoCalculator.BoundingBox.class);
        verify(googlePlacesClient, times(2)).fetchPlaces(
                lat.capture(), lng.capture(), radius.capture(), eq(FoodMood.ALL), box.capture(), any()
        );

        // 첫 조회는 고른 반경에 격자 여유를 더한 만큼만 본다
        assertThat(radius.getAllValues().get(0)).isEqualTo(880);
        GeoCalculator.BoundingBox tile = box.getValue();
        assertThat(LAT).isBetween(tile.minLat(), tile.maxLat());
        assertThat(LNG).isBetween(tile.minLng(), tile.maxLng());
        GeoCalculator geo = new GeoCalculator();
        for (double cornerLat : new double[] {tile.minLat(), tile.maxLat()}) {
            for (double cornerLng : new double[] {tile.minLng(), tile.maxLng()}) {
                assertThat(geo.distanceMeters(lat.getValue(), lng.getValue(), cornerLat, cornerLng))
                        .isLessThanOrEqualTo(radius.getValue());
            }
        }
    }

    @Test
    void returnsEveryPassingRestaurantBeyondTheOldLimitOfTwentyFive() {
        givenUpstream(FoodMood.ALL, IntStream.range(0, 60)
                .mapToObj(i -> openAllWeek("shop-" + i, "ramen", null))
                .toArray(NormalizedUpstreamPlace[]::new));

        assertThat(search(FoodMood.ALL)).hasSize(60);
    }

    @Test
    void showsCafesOnlyInTheCafeDeck() {
        givenUpstream(FoodMood.CAFE, openAllWeek("coffee", "cafe", null));
        givenUpstream(FoodMood.ALL, openAllWeek("ramen-shop", "ramen", null));

        assertThat(search(FoodMood.CAFE)).extracting(CandidateItemDto::id).containsExactly("coffee");
        assertThat(search(FoodMood.ALL)).extracting(CandidateItemDto::id).containsExactly("ramen-shop");
    }

    @Test
    void showsNewlyCollectedRestaurantsInDecksThatWereAlreadyOpened() {
        givenUpstream(FoodMood.ALL, openAllWeek("popular", "sushi", null));
        givenUpstream(FoodMood.RAMEN, openAllWeek("ramen-shop", "ramen", null));
        assertThat(search(FoodMood.ALL)).extracting(CandidateItemDto::id).containsExactly("popular");

        search(FoodMood.RAMEN);

        // 캐시에 남은 전체 덱을 그대로 돌려주면 방금 찾은 라멘집이 빠진다
        assertThat(search(FoodMood.ALL)).extracting(CandidateItemDto::id)
                .containsExactlyInAnyOrder("popular", "ramen-shop");
        verifyUpstreamCalls(FoodMood.ALL, 1);
    }

    @Test
    void answersWithStoredRestaurantsWhenTheFirstSearchOfANewAreaFails() {
        givenTruncatedUpstream(FoodMood.ALL, openAllWeek("stored", "ramen", null));
        searchAtDepth(0);
        givenUpstreamFailure(FoodMood.ALL);

        // 첫 조회의 원을 벗어나는 400m 떨어진 위치
        CandidateResponse fallback = candidateService.findCandidates(LAT + 0.0036, LNG, 800, FoodMood.ALL, false, 0);
        assertThat(fallback.candidates()).extracting(CandidateItemDto::id).containsExactly("stored");
        assertThat(fallback.remaining()).isPositive();

        // 더 보여달라는 요청에는 실패를 알리고, 한 요청에서 잇달아 호출하지 않는다
        clearInvocations(googlePlacesClient);
        assertThatThrownBy(() -> candidateService.findCandidates(LAT + 0.0036, LNG, 800, FoodMood.ALL, false, 1))
                .isInstanceOf(UpstreamPlacesException.class);
        verifyUpstreamCalls(FoodMood.ALL, 1);

        // 실패한 응답은 캐시에 싣지 않아 다음 요청에서 다시 시도한다
        givenTruncatedUpstream(FoodMood.ALL, openAllWeek("recovered", "ramen", null));
        assertThat(candidateService.findCandidates(LAT + 0.0036, LNG, 800, FoodMood.ALL, false, 0).candidates())
                .extracting(CandidateItemDto::id).containsExactlyInAnyOrder("stored", "recovered");
    }

    @Test
    void reportsUpstreamFailureWhenNothingIsStoredOrTheNextTileFails() {
        givenUpstreamFailure(FoodMood.ALL);
        assertThatThrownBy(() -> searchAtDepth(0)).isInstanceOf(UpstreamPlacesException.class);

        givenTruncatedUpstream(FoodMood.ALL, openAllWeek("stored", "ramen", null));
        searchAtDepth(0);
        givenUpstreamFailure(FoodMood.ALL);
        assertThatThrownBy(() -> searchAtDepth(1)).isInstanceOf(UpstreamPlacesException.class);
        assertThat(searchAtDepth(0).candidates()).extracting(CandidateItemDto::id).containsExactly("stored");
    }

    @Test
    void lowersTheQualityFloorOnlyOnRequest() {
        givenUpstream(FoodMood.ALL,
                rated("trusted", 3.8, 30), rated("low-rating", 3.0, 500), rated("few-reviews", 4.5, 5),
                rated("bad", 2.9, 500), rated("unverified", 5.0, 4));

        assertThat(search(FoodMood.ALL)).extracting(CandidateItemDto::id).containsExactly("trusted");
        assertThat(candidateService.findCandidates(LAT, LNG, 800, FoodMood.ALL, true, 0).candidates())
                .extracting(CandidateItemDto::id).containsExactlyInAnyOrder("trusted", "low-rating", "few-reviews");
    }

    private List<CandidateItemDto> search(FoodMood mood) {
        return candidateService.findCandidates(LAT, LNG, 800, mood, false, 0).candidates();
    }

    private CandidateResponse searchAtDepth(int depth) {
        return candidateService.findCandidates(LAT, LNG, 800, FoodMood.ALL, false, depth);
    }

    private void setTokyoTime(String localDateTime) {
        when(clock.instant()).thenReturn(
                LocalDateTime.parse(localDateTime).atZone(TokyoOpeningHoursEvaluator.TOKYO_ZONE).toInstant()
        );
    }

    private void givenUpstream(FoodMood mood, NormalizedUpstreamPlace... places) {
        givenUpstream(mood, new UpstreamPlaces(List.of(places), false));
    }

    private void givenTruncatedUpstream(FoodMood mood, NormalizedUpstreamPlace... places) {
        givenUpstream(mood, new UpstreamPlaces(List.of(places), true));
    }

    private void givenUpstream(FoodMood mood, UpstreamPlaces found) {
        doReturn(found).when(googlePlacesClient)
                .fetchPlaces(anyDouble(), anyDouble(), anyInt(), eq(mood), any(), any());
    }

    private void givenUpstreamFailure(FoodMood mood) {
        doThrow(new UpstreamPlacesException("quota", null)).when(googlePlacesClient)
                .fetchPlaces(anyDouble(), anyDouble(), anyInt(), eq(mood), any(), any());
    }

    private void verifyUpstreamCalls(FoodMood mood, int count) {
        verify(googlePlacesClient, times(count))
                .fetchPlaces(anyDouble(), anyDouble(), anyInt(), eq(mood), any(), any());
    }

    private static NormalizedUpstreamPlace openAllWeek(String id, String category, String nameLocal) {
        return place(id, category, nameLocal, new DatedOpeningPeriod(LocalDateTime.parse("2026-12-19T00:00"), null));
    }

    private static NormalizedUpstreamPlace place(String id, String category, DatedOpeningPeriod... dated) {
        return place(id, category, null, dated);
    }

    private static NormalizedUpstreamPlace rated(String id, double rating, int userRatingCount) {
        NormalizedUpstreamPlace p = openAllWeek(id, "ramen", null);
        return new NormalizedUpstreamPlace(
                p.placeId(), p.nameKo(), p.nameLocal(), p.category(), true, p.lat(), p.lng(), rating, userRatingCount,
                p.priceLabel(), p.shortAddress(), p.photoRefs(), p.openingPeriods(), p.openNowSnapshot(), p.datedPeriods()
        );
    }

    private static NormalizedUpstreamPlace movedTo(double lng, NormalizedUpstreamPlace p) {
        return new NormalizedUpstreamPlace(
                p.placeId(), p.nameKo(), p.nameLocal(), p.category(), true, p.lat(), lng, p.rating(), p.userRatingCount(),
                p.priceLabel(), p.shortAddress(), p.photoRefs(), p.openingPeriods(), p.openNowSnapshot(), p.datedPeriods()
        );
    }

    /** 검색한 카테고리와 다른 음식을 파는 식당. */
    private static NormalizedUpstreamPlace ofAnotherDish(NormalizedUpstreamPlace p) {
        return new NormalizedUpstreamPlace(
                p.placeId(), p.nameKo(), p.nameLocal(), p.category(), false, p.lat(), p.lng(), p.rating(), p.userRatingCount(),
                p.priceLabel(), p.shortAddress(), p.photoRefs(), p.openingPeriods(), p.openNowSnapshot(), p.datedPeriods()
        );
    }

    /** 먼저 시작한 수집을 기다리기 시작할 때까지 기다린다. */
    private static void awaitWaiting(Thread thread) throws InterruptedException {
        for (int i = 0; i < 1_000 && thread.getState() != Thread.State.WAITING; i++) {
            Thread.sleep(10);
        }
    }

    /** 주간 영업시간표로는 매일 00:30-23:30 영업 중인 식당. */
    private static NormalizedUpstreamPlace place(
            String id, String category, String nameLocal, DatedOpeningPeriod... dated
    ) {
        List<OpeningPeriod> weekly = IntStream.range(0, 7)
                .mapToObj(day -> new OpeningPeriod(day, 0, 30, day, 23, 30))
                .toList();
        return new NormalizedUpstreamPlace(
                id, "식당 " + id, nameLocal, category, true, LAT, LNG, 4.2, 120, null, "Shinjuku",
                List.of("places/" + id + "/photos/1"), weekly, true, List.of(dated)
        );
    }

    private static DatedOpeningPeriod period(String opensAt, String closesAt) {
        return new DatedOpeningPeriod(LocalDateTime.parse(opensAt), LocalDateTime.parse(closesAt));
    }
}
