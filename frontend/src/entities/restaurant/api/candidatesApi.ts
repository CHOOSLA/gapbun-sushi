import {
  CandidateResponseSchema,
  TOKYO_PRESETS_FALLBACK,
  TokyoPresetSchema,
  WALKING_RADIUS_META,
  type CandidateResponse,
  type SelectableMoodId,
  type TokyoPreset,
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
  presets: z.array(TokyoPresetSchema).min(1),
});

export async function fetchTokyoPresets(): Promise<ReadonlyArray<TokyoPreset>> {
  try {
    const res = await fetch(`${API_BASE}/api/v1/presets`, {
      headers: { Accept: 'application/json' },
    });
    if (!res.ok) {
      return TOKYO_PRESETS_FALLBACK;
    }
    const parsed = PresetsResponseSchema.parse(await res.json());
    return parsed.presets;
  } catch {
    return TOKYO_PRESETS_FALLBACK;
  }
}
