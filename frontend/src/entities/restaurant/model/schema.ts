import { z } from 'zod';

export const FoodMoodIdSchema = z.enum([
  'all',
  'ramen',
  'sushi',
  'tonkatsu',
  'yakiniku',
  'donburi',
  'izakaya',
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
  candidates: z.array(RestaurantCandidateSchema),
});

export type CandidateResponse = z.infer<typeof CandidateResponseSchema>;

export const TokyoPresetSchema = z.object({
  id: z.string().min(1),
  label: z.string().min(1),
  subLabel: z.string().min(1),
  lat: z.number(),
  lng: z.number(),
});

export type TokyoPreset = z.infer<typeof TokyoPresetSchema>;

export const TOKYO_PRESETS_FALLBACK: ReadonlyArray<TokyoPreset> = [
  { id: 'shinjuku', label: '신주쿠역', subLabel: '가부키초, 니시신주쿠', lat: 35.6896, lng: 139.7006 },
  { id: 'shibuya', label: '시부야역', subLabel: '스크램블, 센타가이', lat: 35.658, lng: 139.7016 },
  { id: 'ginza', label: '긴자역', subLabel: '긴자, 유라쿠초', lat: 35.6712, lng: 139.765 },
  { id: 'tokyo_station', label: '도쿄역', subLabel: '마루노우치, 야에스', lat: 35.6812, lng: 139.7671 },
  { id: 'asakusa', label: '아사쿠사', subLabel: '카미나리몬, 센소지', lat: 35.7111, lng: 139.7964 },
  { id: 'akihabara', label: '아키하바라역', subLabel: '전기거리, 칸다', lat: 35.6984, lng: 139.7731 },
];
