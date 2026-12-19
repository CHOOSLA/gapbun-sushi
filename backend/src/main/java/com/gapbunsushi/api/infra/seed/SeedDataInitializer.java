package com.gapbunsushi.api.infra.seed;

import com.gapbunsushi.api.domain.entity.RestaurantEntity;
import com.gapbunsushi.api.domain.model.OpeningPeriod;
import com.gapbunsushi.api.domain.repository.RestaurantRepository;
import com.gapbunsushi.api.domain.repository.SyncedGridCellRepository;
import com.gapbunsushi.api.domain.service.RestaurantJsonCodec;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class SeedDataInitializer implements ApplicationRunner {

    public static final String SEED_PLACE_ID_PREFIX = "ChIJ_seed_";

    // 이 값을 쓰는 시드의 평점과 리뷰 수는 품질 기준을 통과시키는 자리 채움이다. 가격대는 확인하지 않아 비워 둔다
    private static final double SEED_RATING = 4.0;
    private static final int SEED_RATING_COUNT = 100;

    private final RestaurantRepository restaurantRepository;
    private final SyncedGridCellRepository syncedGridCellRepository;
    private final RestaurantJsonCodec jsonCodec;
    private final String googlePlacesApiKey;

    public SeedDataInitializer(
            RestaurantRepository restaurantRepository,
            SyncedGridCellRepository syncedGridCellRepository,
            RestaurantJsonCodec jsonCodec,
            @Value("${app.places.api-key:}") String googlePlacesApiKey
    ) {
        this.restaurantRepository = restaurantRepository;
        this.syncedGridCellRepository = syncedGridCellRepository;
        this.jsonCodec = jsonCodec;
        this.googlePlacesApiKey = googlePlacesApiKey;
    }

    public boolean isLiveApiKeyConfigured() {
        return googlePlacesApiKey != null && !googlePlacesApiKey.isBlank();
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (isLiveApiKeyConfigured()) {
            // 키 없이 띄웠던 DB 에 남은 시드(24시간 영업 가짜)가 실데이터 사이에 섞이지 않게 걷어낸다
            restaurantRepository.deleteByPlaceIdStartingWith(SEED_PLACE_ID_PREFIX);
            // 날짜별 영업시간이 없던 버전의 수집분은 임시 휴무를 알 수 없다.
            // 수집 기록까지 비워야 만료를 기다리지 않고 다음 조회에서 다시 받아 온다.
            long outdated = restaurantRepository.deleteByHoursValidUntilIsNull();
            if (outdated > 0 || restaurantRepository.count() == 0) {
                syncedGridCellRepository.deleteAllInBatch();
            }
            return;
        }
        // 시드만 든 DB 면 이후 버전에서 추가된 거점의 시드까지 채운다
        if (restaurantRepository.count() == restaurantRepository.countByPlaceIdStartingWith(SEED_PLACE_ID_PREFIX)) {
            seedCuratedFixtures();
        }
    }

    @Transactional
    public void seedCuratedFixtures() {
        Instant now = Instant.now();
        // Open all week 00:00 - 24:00 so pre-trip testing at any hour (even 2 AM KST) yields rich decks,
        // plus specialized late-night / closing-soon entries.
        List<OpeningPeriod> openAllDay = List.of(new OpeningPeriod(0, 0, 0, null, null, null));
        String allDayJson = jsonCodec.writeOpeningPeriods(openAllDay);

        List<RestaurantEntity> seeds = new ArrayList<>();

        // 1. Shinjuku (35.6896, 139.7006)
        seeds.add(seed("ChIJ_seed_shinjuku_fuunji", "풍운아 신주쿠 본점", "風雲児 新宿本店", "ramen",
                35.6871, 139.6968, 4.3, 3840, "¥1,000~1,500", "2-14-3 Yoyogi, Shibuya",
                List.of("mock/ramen/1", "mock/ramen/2"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_shinjuku_tatsukichi", "타츠키치 신주쿠 (쿠시카츠)", "串かつ たつきち 新宿", "tonkatsu",
                35.6914, 139.7031, 4.4, 920, "¥3,000~5,000", "3-34-11 Shinjuku",
                List.of("mock/tonkatsu/1", "mock/tonkatsu/2"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_shinjuku_himawari", "히마와리 스시 신주쿠", "ひまわり寿司 新都心店", "sushi",
                35.6892, 139.6975, 4.1, 2150, "¥1,500~3,000", "1-15-3 Nishishinjuku",
                List.of("mock/sushi/1", "mock/sushi/2"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_shinjuku_motomura", "규카츠 모토무라 신주쿠 미나미구치", "牛かつ もと村 新宿南口店", "yakiniku",
                35.6885, 139.7019, 4.5, 4610, "¥1,500~2,500", "3-32-2 Shinjuku",
                List.of("mock/yakiniku/1", "mock/yakiniku/2"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_shinjuku_omoide", "오모이데 요코초 야키토리 알바트로스", "思い出横丁 焼鳥", "izakaya",
                35.6929, 139.6996, 4.2, 780, "¥2,000~4,000", "1-2 Nishishinjuku",
                List.of("mock/izakaya/1", "mock/izakaya/2"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_shinjuku_ootoya", "오오토야 신주쿠 히가시구치 정식", "大戸屋ごはん処 新宿東口", "donburi",
                35.6911, 139.7024, 4.0, 640, "¥1,000~1,800", "3-21-6 Shinjuku",
                List.of("mock/donburi/1", "mock/donburi/2"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_shinjuku_kisoji", "키소지 신주쿠산초메점 (샤브샤브)", "木曽路 新宿三丁目店", "hotpot",
                35.6918, 139.7032, SEED_RATING, SEED_RATING_COUNT, null, "3-17-5 Shinjuku",
                List.of("mock/hotpot/1", "mock/hotpot/2"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_shinjuku_acacia", "아카시아 신주쿠 본점 (롤캐비지)", "アカシア 新宿本店", "western",
                35.6932, 139.7016, SEED_RATING, SEED_RATING_COUNT, null, "3-22-10 Shinjuku",
                List.of("mock/western/1", "mock/western/2"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_shinjuku_rouben", "라오벤 교자관 신주쿠 본점", "老辺餃子舘 新宿本店", "asian",
                35.6889, 139.6986, SEED_RATING, SEED_RATING_COUNT, null, "1-18-1 Nishishinjuku",
                List.of("mock/asian/1", "mock/asian/2"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_shinjuku_lambre", "명곡 카페 란부루 신주쿠", "らんぶる 新宿", "cafe",
                35.6907, 139.7040, SEED_RATING, SEED_RATING_COUNT, null, "3-31-3 Shinjuku",
                List.of("mock/cafe/1", "mock/cafe/2"), allDayJson, now));

        // 2. Shibuya (35.6580, 139.7016)
        seeds.add(seed("ChIJ_seed_shibuya_ichiran", "이치란 시부야점", "一蘭 渋谷店", "ramen",
                35.6611, 139.7010, 4.3, 5230, "¥1,000~2,000", "1-22-7 Jinnan, Shibuya",
                List.of("mock/ramen/2", "mock/ramen/3"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_shibuya_katsumidori", "천하스시 / 카츠미도리 시부야 세이부", "回し寿司 活 渋谷", "sushi",
                35.6604, 139.7011, 4.3, 3910, "¥2,000~3,500", "21-1 Udagawacho, Shibuya",
                List.of("mock/sushi/2", "mock/sushi/3"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_shibuya_zuicho", "즈이초 시부야 카츠동", "瑞兆 渋谷", "donburi",
                35.6625, 139.6955, 4.4, 1480, "¥1,000~1,500", "41-26 Udagawacho, Shibuya",
                List.of("mock/donburi/2", "mock/tonkatsu/1"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_shibuya_han_no_daidokoro", "한노다이도코로 도겐자카 야키니쿠", "韓の台所 道玄坂店", "yakiniku",
                35.6588, 139.6982, 4.4, 1120, "¥4,000~6,000", "2-29-8 Dogenzaka, Shibuya",
                List.of("mock/yakiniku/2", "mock/yakiniku/1"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_shibuya_toritake", "토리타케 시부야 야키토리 본점", "鳥竹 総本店", "izakaya",
                35.6581, 139.6991, 4.1, 1340, "¥2,500~4,000", "1-6-1 Dogenzaka, Shibuya",
                List.of("mock/izakaya/2", "mock/izakaya/1"), allDayJson, now));

        // 3. Ginza (35.6712, 139.7650)
        seeds.add(seed("ChIJ_seed_ginza_kagari", "긴자 카가리 본점 (토리파이탄 라멘)", "銀座 篝 本店", "ramen",
                35.6721, 139.7623, 4.2, 3190, "¥1,200~2,000", "6-4-12 Ginza, Chuo",
                List.of("mock/ramen/3", "mock/ramen/1"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_ginza_nemuro", "네무로 하나마루 긴자점", "根室花まる 銀座店", "sushi",
                35.6720, 139.7618, 4.3, 4120, "¥2,500~4,500", "5-2-1 Ginza, Chuo",
                List.of("mock/sushi/3", "mock/sushi/1"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_ginza_bairin", "긴자 바이린 본점 (돈카츠)", "銀座梅林 本店", "tonkatsu",
                35.6703, 139.7658, 4.3, 1870, "¥2,000~3,500", "7-8-1 Ginza, Chuo",
                List.of("mock/tonkatsu/2", "mock/tonkatsu/1"), allDayJson, now));

        // 4. Tokyo Station (35.6812, 139.7671)
        seeds.add(seed("ChIJ_seed_tokyo_rokurinsha", "로쿠린샤 도쿄역 라멘 스트리트", "六厘舎 東京駅", "ramen",
                35.6802, 139.7681, 4.2, 4890, "¥1,000~1,500", "1-9-1 Marunouchi, Chiyoda",
                List.of("mock/ramen/1", "mock/ramen/3"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_tokyo_manten", "만텐 스시 마루노우치", "まんてん鮨 丸の内", "sushi",
                35.6786, 139.7634, 4.5, 2240, "¥4,000~8,000", "2-6-1 Marunouchi, Chiyoda",
                List.of("mock/sushi/1", "mock/sushi/3"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_tokyo_yabaton", "야바톤 도쿄역 그랑루프점 (미소카츠)", "矢場とん 東京駅グランルーフ店", "tonkatsu",
                35.6798, 139.7684, 4.1, 1390, "¥1,500~2,500", "1-9-1 Marunouchi, Chiyoda",
                List.of("mock/tonkatsu/1", "mock/donburi/1"), allDayJson, now));

        // 5. Asakusa (35.7111, 139.7964)
        seeds.add(seed("ChIJ_seed_asakusa_daikokuya", "다이코쿠야 텐동 아사쿠사 본점", "大黒家天麩羅 本店", "tonkatsu",
                35.7131, 139.7955, 4.0, 3290, "¥1,800~2,800", "1-38-10 Asakusa, Taito",
                List.of("mock/tonkatsu/2", "mock/donburi/2"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_asakusa_hoppy", "아사쿠사 홉피 거리 쇼헤이 이자카야", "浅草 ホッピー通り 正ちゃん", "izakaya",
                35.7138, 139.7938, 4.2, 1140, "¥2,000~3,500", "2-7-13 Asakusa, Taito",
                List.of("mock/izakaya/1", "mock/izakaya/2"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_asakusa_yoroiya", "아사쿠사 멘마치 요로이야 라멘", "浅草名代らーめん 与ろゐ屋", "ramen",
                35.7134, 139.7959, 4.3, 1750, "¥1,000~1,500", "1-36-7 Asakusa, Taito",
                List.of("mock/ramen/2", "mock/ramen/1"), allDayJson, now));

        // 6. Akihabara (35.6984, 139.7731)
        seeds.add(seed("ChIJ_seed_akiba_marugo", "돈카츠 마루고 아키하바라", "とんかつ 丸五", "tonkatsu",
                35.6988, 139.7706, 4.4, 2940, "¥2,000~3,000", "1-8-14 Sotokanda, Chiyoda",
                List.of("mock/tonkatsu/1", "mock/tonkatsu/2"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_akiba_ichi_ni_san", "규카츠 이치니산 아키하바라 본점", "牛かつ 壱弐参", "yakiniku",
                35.7008, 139.7715, 4.5, 4310, "¥1,600~2,500", "3-13-7 Sotokanda, Chiyoda",
                List.of("mock/yakiniku/1", "mock/yakiniku/2"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_akiba_kanda_matsuya", "칸다 마츠야 노포 소바", "神田まつや", "ramen",
                35.6956, 139.7700, 4.3, 3580, "¥1,000~2,000", "1-13 Kanda Sudacho, Chiyoda",
                List.of("mock/ramen/3", "mock/donburi/1"), allDayJson, now));

        // 7. Tenjin (33.5913, 130.3986)
        seeds.add(seed("ChIJ_seed_tenjin_shinshin", "하카타 라멘 신신 텐진본점", "博多らーめん ShinShin 天神本店", "ramen",
                33.5928, 130.3969, SEED_RATING, SEED_RATING_COUNT, null, "3-2-19 Tenjin, Chuo",
                List.of("mock/ramen/1", "mock/ramen/2"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_tenjin_hyotan", "효탄 회전초밥 솔라리아 스테이지", "ひょうたんの回転寿司", "sushi",
                33.5892, 130.3995, SEED_RATING, SEED_RATING_COUNT, null, "2-11-3 Tenjin, Chuo",
                List.of("mock/sushi/1", "mock/sushi/2"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_tenjin_hamakatsu", "돈카츠 하마카츠 후쿠오카 텐진점", "とんかつ濵かつ 福岡天神店", "tonkatsu",
                33.5916, 130.3992, SEED_RATING, SEED_RATING_COUNT, null, "1-12-7 Tenjin, Chuo",
                List.of("mock/tonkatsu/1", "mock/tonkatsu/2"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_tenjin_pietro", "피에트로 본점 센트랄레 (파스타)", "ピエトロ本店 セントラーレ", "western",
                33.5919, 130.3962, SEED_RATING, SEED_RATING_COUNT, null, "3-4-5 Tenjin, Chuo",
                List.of("mock/western/1", "mock/western/2"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_tenjin_kitsune", "카페 키츠네 후쿠오카", "Café Kitsuné Fukuoka", "cafe",
                33.5907, 130.4001, SEED_RATING, SEED_RATING_COUNT, null, "1-11-1 Tenjin, Chuo",
                List.of("mock/cafe/2", "mock/cafe/1"), allDayJson, now));

        // 8. Daimyo (33.5881, 130.3938)
        seeds.add(seed("ChIJ_seed_daimyo_hirao", "텐푸라 히라오 다이묘점", "天麩羅処ひらお 大名店", "tonkatsu",
                33.5888, 130.3943, SEED_RATING, SEED_RATING_COUNT, null, "2-6-20 Daimyo, Chuo",
                List.of("mock/tonkatsu/2", "mock/tonkatsu/1"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_daimyo_ippudo", "하카타 잇푸도 다이묘 본점", "博多 一風堂 大名本店", "ramen",
                33.5878, 130.3959, SEED_RATING, SEED_RATING_COUNT, null, "1-13-14 Daimyo, Chuo",
                List.of("mock/ramen/2", "mock/ramen/3"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_daimyo_chikae", "치카에 후쿠오카점 (해산물)", "稚加榮 福岡店", "sushi",
                33.5877, 130.3921, SEED_RATING, SEED_RATING_COUNT, null, "2-2-17 Daimyo, Chuo",
                List.of("mock/sushi/2", "mock/sushi/3"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_daimyo_kiwamiya", "야키니쿠 키와미야 다이묘점", "焼肉 極味や 大名店", "yakiniku",
                33.5869, 130.3948, SEED_RATING, SEED_RATING_COUNT, null, "1-11-4 Daimyo, Chuo",
                List.of("mock/yakiniku/1", "mock/yakiniku/2"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_daimyo_tashu", "모츠나베 타슈 다이묘 본점", "もつ鍋 田しゅう 福岡大名本店", "hotpot",
                33.5864, 130.3951, SEED_RATING, SEED_RATING_COUNT, null, "1-3-6 Daimyo, Chuo",
                List.of("mock/hotpot/1", "mock/hotpot/2"), allDayJson, now));

        // 9. Imaizumi (33.5849, 130.3984)
        seeds.add(seed("ChIJ_seed_imaizumi_fishman", "하카타 로바타 피시맨 (해산물 이자카야)", "博多炉端 魚男 FISH MAN", "izakaya",
                33.5844, 130.3996, SEED_RATING, SEED_RATING_COUNT, null, "1-4-23 Imaizumi, Chuo",
                List.of("mock/izakaya/1", "mock/izakaya/2"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_imaizumi_wappa", "텐진 왓파 정식당", "天神わっぱ定食堂", "donburi",
                33.5866, 130.4007, SEED_RATING, SEED_RATING_COUNT, null, "1-11-7 Imaizumi, Chuo",
                List.of("mock/donburi/1", "mock/donburi/2"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_imaizumi_hanamidori", "하카타 하나미도리 텐진점 (미즈타키)", "水たき料亭 博多華味鳥 天神店", "hotpot",
                33.5866, 130.3987, SEED_RATING, SEED_RATING_COUNT, null, "1-20-2 Imaizumi, Chuo",
                List.of("mock/hotpot/2", "mock/hotpot/1"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_imaizumi_fukushinro", "후쿠신로 (중화요리)", "福新楼", "asian",
                33.5859, 130.3986, SEED_RATING, SEED_RATING_COUNT, null, "1-17-8 Imaizumi, Chuo",
                List.of("mock/asian/2", "mock/asian/1"), allDayJson, now));

        // 10. Yakuin (33.5824, 130.4017)
        seeds.add(seed("ChIJ_seed_yakuin_suikyo", "토리카와 스이쿄 야쿠인 본점 (닭껍질 꼬치)", "とりかわ粋恭 薬院本店", "izakaya",
                33.5820, 130.3972, SEED_RATING, SEED_RATING_COUNT, null, "1-11-15 Yakuin, Chuo",
                List.of("mock/izakaya/2", "mock/izakaya/1"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_yakuin_yamanaka", "스시캇포 야마나카 본점", "鮨割烹 やま中 本店", "sushi",
                33.5831, 130.4026, SEED_RATING, SEED_RATING_COUNT, null, "2-8-8 Watanabedori, Chuo",
                List.of("mock/sushi/3", "mock/sushi/1"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_yakuin_inaba", "이나바 우동 와타나베도리점", "因幡うどん 渡辺通店", "ramen",
                33.5820, 130.4042, SEED_RATING, SEED_RATING_COUNT, null, "2-3-1 Watanabedori, Chuo",
                List.of("mock/ramen/3", "mock/ramen/1"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_yakuin_umeyama", "우메야마 텟페이 식당 본점 (생선 정식)", "梅山鉄平食堂 本店", "donburi",
                33.5856, 130.4044, SEED_RATING, SEED_RATING_COUNT, null, "3-6-1 Watanabedori, Chuo",
                List.of("mock/donburi/2", "mock/donburi/1"), allDayJson, now));

        // 11. Nakasu (33.5935, 130.4056)
        seeds.add(seed("ChIJ_seed_nakasu_ichiran", "이치란 본사총본점", "一蘭 本社総本店", "ramen",
                33.5932, 130.4046, SEED_RATING, SEED_RATING_COUNT, null, "5-3-2 Nakasu, Hakata",
                List.of("mock/ramen/1", "mock/ramen/3"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_nakasu_mentaiju", "원조 하카타 멘타이쥬 (명란 덮밥)", "元祖博多めんたい重", "donburi",
                33.5912, 130.4041, SEED_RATING, SEED_RATING_COUNT, null, "6-15 Nishinakasu, Chuo",
                List.of("mock/donburi/1", "mock/donburi/2"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_nakasu_nobuhide", "텐카노 야키토리 노부히데 본점", "天下の焼鳥 信秀本店", "izakaya",
                33.5963, 130.4064, SEED_RATING, SEED_RATING_COUNT, null, "8-8 Shimokawabatamachi, Hakata",
                List.of("mock/izakaya/1", "mock/izakaya/2"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_nakasu_kawataro", "카와타로 나카스 본점 (오징어 회)", "河太郎 中洲本店", "sushi",
                33.5901, 130.4093, SEED_RATING, SEED_RATING_COUNT, null, "1-6-6 Nakasu, Hakata",
                List.of("mock/sushi/1", "mock/sushi/3"), allDayJson, now));

        // 12. Hakata Station (33.5900, 130.4207)
        seeds.add(seed("ChIJ_seed_hakata_kisuimaru", "키스이마루 하카타 1번가점 (해산물 덮밥)", "博多の海鮮酒場 喜水丸 博多1番街店", "donburi",
                33.5905, 130.4200, SEED_RATING, SEED_RATING_COUNT, null, "1-1 Hakataekichuogai, Hakata",
                List.of("mock/donburi/2", "mock/donburi/1"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_hakata_kiwamiya", "키와미야 하카타점 (함바그)", "極味や 博多店", "yakiniku",
                33.5918, 130.4199, SEED_RATING, SEED_RATING_COUNT, null, "2-1 Hakataekichuogai, Hakata",
                List.of("mock/yakiniku/2", "mock/yakiniku/1"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_hakata_daichi", "다이치노 우동 하카타역 치카텐", "大地のうどん 博多駅ちかてん", "ramen",
                33.5910, 130.4179, SEED_RATING, SEED_RATING_COUNT, null, "2-1-1 Hakataekimae, Hakata",
                List.of("mock/ramen/3", "mock/ramen/2"), allDayJson, now));
        seeds.add(seed("ChIJ_seed_hakata_issou", "하카타 잇소우 하카타역 히가시 본점", "博多一双 博多駅東本店", "ramen",
                33.5864, 130.4251, SEED_RATING, SEED_RATING_COUNT, null, "3-1-6 Hakataekihigashi, Hakata",
                List.of("mock/ramen/2", "mock/ramen/1"), allDayJson, now));

        restaurantRepository.saveAll(seeds);
    }

    private RestaurantEntity seed(
            String placeId,
            String nameKo,
            String nameLocal,
            String category,
            double lat,
            double lng,
            double rating,
            int ratingCount,
            String priceLabel,
            String shortAddress,
            List<String> photoRefs,
            String periodsJson,
            Instant now
    ) {
        return new RestaurantEntity(
                placeId,
                nameKo,
                nameLocal,
                category,
                lat,
                lng,
                rating,
                ratingCount,
                priceLabel,
                shortAddress,
                jsonCodec.writePhotoRefs(photoRefs),
                periodsJson,
                true,
                now
        );
    }
}
