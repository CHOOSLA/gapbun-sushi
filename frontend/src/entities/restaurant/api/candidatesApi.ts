import {
  CandidateResponseSchema,
  HUB_PRESETS_FALLBACK,
  HubPresetSchema,
  WALKING_RADIUS_META,
  type CandidateResponse,
  type HubPreset,
  type SelectableMoodId,
  type WalkingRadiusStep,
} from '@/entities/restaurant/model/schema';
import { z } from 'zod';

const API_BASE = import.meta.env.VITE_API_BASE_URL ?? '';

export interface FetchCandidatesParams {
  lat: number;
  lng: number;
  radiusStep: WalkingRadiusStep;
  mood: SelectableMoodId;
  relaxQuality?: boolean;
  /** 반경 안에서 이어서 조회한 구역이 이 값보다 적으면 서버가 다음 구역 하나를 더 수집한다 */
  depth?: number;
  signal?: AbortSignal;
}

export async function fetchCandidates(
  params: FetchCandidatesParams
): Promise<CandidateResponse> {
  const radiusMeters = WALKING_RADIUS_META[params.radiusStep].meters;
  const search = new URLSearchParams({
    lat: String(params.lat),
    lng: String(params.lng),
    radius: String(radiusMeters),
    mood: params.mood,
    relaxQuality: String(Boolean(params.relaxQuality)),
    depth: String(params.depth ?? 0),
  });

  const res = await fetch(`${API_BASE}/api/v1/candidates?${search.toString()}`, {
    method: 'GET',
    headers: { Accept: 'application/json' },
    signal: params.signal,
  });

  if (!res.ok) {
    let message = '주변 식당 정보를 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.';
    try {
      const errBody = (await res.json()) as { message?: string };
      if (errBody?.message) {
        message = errBody.message;
      }
    } catch {
      // keep fallback message
    }
    throw new Error(message);
  }

  const rawJson: unknown = await res.json();
  return CandidateResponseSchema.parse(rawJson);
}

const PresetsResponseSchema = z.object({
  presets: z.array(HubPresetSchema).min(1),
});

export async function fetchHubPresets(): Promise<ReadonlyArray<HubPreset>> {
  try {
    const res = await fetch(`${API_BASE}/api/v1/presets`, {
      headers: { Accept: 'application/json' },
    });
    if (!res.ok) {
      return HUB_PRESETS_FALLBACK;
    }
    const parsed = PresetsResponseSchema.parse(await res.json());
    return parsed.presets;
  } catch {
    return HUB_PRESETS_FALLBACK;
  }
}
