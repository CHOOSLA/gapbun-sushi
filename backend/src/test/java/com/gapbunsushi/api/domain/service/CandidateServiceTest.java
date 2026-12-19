package com.gapbunsushi.api.domain.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.gapbunsushi.api.config.AppInfrastructureConfig;
import com.gapbunsushi.api.domain.model.CachedRestaurantRecord;
import com.gapbunsushi.api.domain.model.DatedOpeningPeriod;
import com.gapbunsushi.api.domain.model.FoodMood;
import com.gapbunsushi.api.domain.model.OpeningPeriod;
import com.gapbunsushi.api.domain.repository.RestaurantRepository;
import com.gapbunsushi.api.domain.repository.SyncedGridCellRepository;
import com.gapbunsushi.api.infra.google.GooglePlacesClient;
import com.gapbunsushi.api.infra.google.GooglePlacesClient.NormalizedUpstreamPlace;
import com.gapbunsushi.api.web.dto.CandidateItemDto;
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
        AppInfrastructureConfig.class, CandidateService.class, GeoCalculator.class,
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
    private Cache<String, List<CachedRestaurantRecord>> gridCandidatesCache;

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

        search(FoodMood.TONKATSU);
        search(FoodMood.DONBURI);

        // 전체 검색이 장르를 알아내지 못해도 카테고리 검색이 정한 대표 카테고리를 유지한다
        assertThat(search(FoodMood.ALL)).extracting(CandidateItemDto::category).containsExactly("donburi");
        assertThat(search(FoodMood.TONKATSU)).extracting(CandidateItemDto::category).containsExactly("tonkatsu");
        assertThat(search(FoodMood.DONBURI)).extracting(CandidateItemDto::category).containsExactly("donburi");
        assertThat(search(FoodMood.RAMEN)).isEmpty();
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
                    return List.of(openAllWeek("shared", "ramen", null));
                });

        FutureTask<List<CandidateItemDto>> first = new FutureTask<>(() -> search(FoodMood.ALL));
        FutureTask<List<CandidateItemDto>> second = new FutureTask<>(() -> search(FoodMood.ALL));
        new Thread(first).start();
        assertThat(collecting.await(10, TimeUnit.SECONDS)).isTrue();
        Thread waiting = new Thread(second);
        waiting.start();
        // 두 번째 요청이 첫 요청을 기다리기 시작한 뒤에 수집을 끝낸다
        for (int i = 0; i < 1_000 && waiting.getState() != Thread.State.BLOCKED; i++) {
            Thread.sleep(10);
        }
        finishCollecting.countDown();

        assertThat(first.get(10, TimeUnit.SECONDS)).extracting(CandidateItemDto::id).containsExactly("shared");
        assertThat(second.get(10, TimeUnit.SECONDS)).extracting(CandidateItemDto::id).containsExactly("shared");
        verifyUpstreamCalls(FoodMood.ALL, 1);
    }

    @Test
    void savesTheSameNewRestaurantFromTwoMoodSearchesAtOnce() throws Exception {
        CyclicBarrier bothCollected = new CyclicBarrier(2);
        for (FoodMood mood : List.of(FoodMood.TONKATSU, FoodMood.DONBURI)) {
            when(googlePlacesClient.fetchPlaces(anyDouble(), anyDouble(), anyInt(), eq(mood), any(), any()))
                    .thenAnswer(invocation -> {
                        bothCollected.await(10, TimeUnit.SECONDS);
                        return List.of(openAllWeek("katsudon-shop", mood.getId(), null));
                    });
        }

        FutureTask<List<CandidateItemDto>> tonkatsu = new FutureTask<>(() -> search(FoodMood.TONKATSU));
        FutureTask<List<CandidateItemDto>> donburi = new FutureTask<>(() -> search(FoodMood.DONBURI));
        new Thread(tonkatsu).start();
        new Thread(donburi).start();

        assertThat(tonkatsu.get(20, TimeUnit.SECONDS)).extracting(CandidateItemDto::id).containsExactly("katsudon-shop");
        assertThat(donburi.get(20, TimeUnit.SECONDS)).extracting(CandidateItemDto::id).containsExactly("katsudon-shop");
    }

    private List<CandidateItemDto> search(FoodMood mood) {
        return candidateService.findCandidates(LAT, LNG, 800, mood, false).candidates();
    }

    private void setTokyoTime(String localDateTime) {
        when(clock.instant()).thenReturn(
                LocalDateTime.parse(localDateTime).atZone(TokyoOpeningHoursEvaluator.TOKYO_ZONE).toInstant()
        );
    }

    private void givenUpstream(FoodMood mood, NormalizedUpstreamPlace... places) {
        when(googlePlacesClient.fetchPlaces(anyDouble(), anyDouble(), anyInt(), eq(mood), any(), any()))
                .thenReturn(List.of(places));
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

    /** 주간 영업시간표로는 매일 00:30-23:30 영업 중인 식당. */
    private static NormalizedUpstreamPlace place(
            String id, String category, String nameLocal, DatedOpeningPeriod... dated
    ) {
        List<OpeningPeriod> weekly = IntStream.range(0, 7)
                .mapToObj(day -> new OpeningPeriod(day, 0, 30, day, 23, 30))
                .toList();
        return new NormalizedUpstreamPlace(
                id, "식당 " + id, nameLocal, category, LAT, LNG, 4.2, 120, null, "Shinjuku",
                List.of("places/" + id + "/photos/1"), weekly, true, List.of(dated)
        );
    }

    private static DatedOpeningPeriod period(String opensAt, String closesAt) {
        return new DatedOpeningPeriod(LocalDateTime.parse(opensAt), LocalDateTime.parse(closesAt));
    }
}
