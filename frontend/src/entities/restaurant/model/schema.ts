import { z } from 'zod';

export const FoodMoodIdSchema = z.enum([
  'all',
  'ramen',
  'sushi',
  'tonkatsu',
  'yakiniku',
  'donburi',
  'izakaya',
  'hotpot',
  'western',
  'asian',
  'cafe',
  'other',
]);

export type FoodMoodId = z.infer<typeof FoodMoodIdSchema>;
export type SelectableMoodId = Exclude<FoodMoodId, 'other'>;

export const WalkingRadiusStepSchema = z.enum(['walk5', 'walk10', 'walk15']);
export type WalkingRadiusStep = z.infer<typeof WalkingRadiusStepSchema>;

export const WALKING_RADIUS_META: Record<
  WalkingRadiusStep,
  { label: string; shortLabel: string; meters: 400 | 800 | 1200 }
> = {
  walk5: { label: '도보 5분', shortLabel: '5분', meters: 400 },
  walk10: { label: '도보 10분', shortLabel: '10분', meters: 800 },
  walk15: { label: '도보 15분', shortLabel: '15분', meters: 1200 },
};

export const FOOD_MOOD_CHIPS: ReadonlyArray<{
  id: SelectableMoodId;
  label: string;
}> = [
  { id: 'all', label: '전체' },
  { id: 'ramen', label: '라멘/면' },
  { id: 'sushi', label: '스시/해산물' },
  { id: 'tonkatsu', label: '돈카츠/튀김' },
  { id: 'yakiniku', label: '야키니쿠/육류' },
  { id: 'donburi', label: '덮밥/정식' },
  { id: 'izakaya', label: '이자카야' },
  { id: 'hotpot', label: '전골/나베' },
  { id: 'western', label: '카레/양식' },
  { id: 'asian', label: '중식/아시아' },
  { id: 'cafe', label: '카페/디저트' },
];

export const RestaurantCandidateSchema = z.object({
  id: z.string().min(1),
  name: z.string().min(1),
  localName: z.string().min(1),
  category: FoodMoodIdSchema,
  categoryLabel: z.string().min(1),
  location: z.object({
    lat: z.number().min(-90).max(90),
    lng: z.number().min(-180).max(180),
  }),
  distanceMeters: z.number().int().positive(),
  walkingMinutes: z.number().int().positive(),
  photos: z.array(z.string().min(1)).min(1).max(3),
  rating: z.number().min(0).max(5),
  userRatingCount: z.number().int().nonnegative(),
  priceLabel: z.string().nullable(),
  isOpenNow: z.literal(true),
  closesAtIso: z.string().nullable(),
  closesAtLabel: z.string().nullable(),
  isClosingSoon: z.boolean(),
  googleMapsDirectionsUrl: z.string().url(),
  shortAddress: z.string().min(1),
});

export type RestaurantCandidate = z.infer<typeof RestaurantCandidateSchema>;

export const CandidateResponseSchema = z.object({
  dataMode: z.enum(['live', 'mock']),
  cacheHit: z.boolean(),
  serverElapsedMs: z.number().nonnegative(),
  context: z.object({
    lat: z.number(),
    lng: z.number(),
    radius: z.number().int(),
    mood: z.string(),
  }),
  depth: z.number().int().nonnegative(),
  remaining: z.number().int().nonnegative(),
  candidates: z.array(RestaurantCandidateSchema),
});

export type CandidateResponse = z.infer<typeof CandidateResponseSchema>;

export const HubPresetSchema = z.object({
  id: z.string().min(1),
  cityLabel: z.string().min(1),
  label: z.string().min(1),
  subLabel: z.string().min(1),
  lat: z.number(),
  lng: z.number(),
});

export type HubPreset = z.infer<typeof HubPresetSchema>;

export const HUB_PRESETS_FALLBACK: ReadonlyArray<HubPreset> = [
  { id: 'shinjuku', cityLabel: '도쿄', label: '신주쿠역', subLabel: '가부키초, 니시신주쿠', lat: 35.6896, lng: 139.7006 },
  { id: 'shibuya', cityLabel: '도쿄', label: '시부야역', subLabel: '스크램블, 센타가이', lat: 35.658, lng: 139.7016 },
  { id: 'ginza', cityLabel: '도쿄', label: '긴자역', subLabel: '긴자, 유라쿠초', lat: 35.6712, lng: 139.765 },
  { id: 'tokyo_station', cityLabel: '도쿄', label: '도쿄역', subLabel: '마루노우치, 야에스', lat: 35.6812, lng: 139.7671 },
  { id: 'asakusa', cityLabel: '도쿄', label: '아사쿠사', subLabel: '카미나리몬, 센소지', lat: 35.7111, lng: 139.7964 },
  { id: 'akihabara', cityLabel: '도쿄', label: '아키하바라역', subLabel: '전기거리, 칸다', lat: 35.6984, lng: 139.7731 },
  { id: 'tenjin', cityLabel: '후쿠오카', label: '텐진역', subLabel: '지하상가, 이와타야', lat: 33.5913, lng: 130.3986 },
  { id: 'daimyo', cityLabel: '후쿠오카', label: '다이묘', subLabel: '니시도리, 아카사카', lat: 33.5881, lng: 130.3938 },
  { id: 'imaizumi', cityLabel: '후쿠오카', label: '이마이즈미', subLabel: '케고, 국체도로', lat: 33.5849, lng: 130.3984 },
  { id: 'yakuin', cityLabel: '후쿠오카', label: '야쿠인역', subLabel: '와타나베도리, 시로가네', lat: 33.5824, lng: 130.4017 },
  { id: 'nakasu', cityLabel: '후쿠오카', label: '나카스', subLabel: '포장마차 거리, 카와바타', lat: 33.5935, lng: 130.4056 },
  { id: 'hakata_station', cityLabel: '후쿠오카', label: '하카타역', subLabel: '하카타구치, 치쿠시구치', lat: 33.59, lng: 130.4207 },
];
