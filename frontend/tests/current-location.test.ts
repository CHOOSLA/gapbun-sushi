import { HUB_PRESETS_FALLBACK } from '@/entities/restaurant/model/schema';
import {
  detectGpsPosition,
  isWithinServiceArea,
} from '@/features/location-context/model/currentLocation';
import { afterEach, describe, expect, it, vi } from 'vitest';

describe('isWithinServiceArea', () => {
  it('accepts every Tokyo and Fukuoka hub', () => {
    for (const hub of HUB_PRESETS_FALLBACK) {
      expect(isWithinServiceArea(hub.lat, hub.lng), hub.label).toBe(true);
    }
  });

  it('accepts Fukuoka Airport and Dazaifu', () => {
    expect(isWithinServiceArea(33.5868, 130.4495)).toBe(true);
    expect(isWithinServiceArea(33.5213, 130.5369)).toBe(true);
  });

  it('rejects Seoul, Busan, and Osaka to trigger the hub picker', () => {
    expect(isWithinServiceArea(37.5665, 126.978)).toBe(false);
    expect(isWithinServiceArea(35.1796, 129.0756)).toBe(false);
    expect(isWithinServiceArea(34.7025, 135.4959)).toBe(false);
  });

  it('does not mix the latitude of one city with the longitude of the other', () => {
    expect(isWithinServiceArea(35.6896, 130.3986)).toBe(false);
    expect(isWithinServiceArea(33.5913, 139.7006)).toBe(false);
  });
});

describe('detectGpsPosition', () => {
  const stubPosition = (latitude: number, longitude: number) => {
    vi.stubGlobal('navigator', {
      geolocation: {
        getCurrentPosition: (onSuccess: PositionCallback) =>
          onSuccess({ coords: { latitude, longitude } } as GeolocationPosition),
      },
    });
  };

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('uses the current position in Tenjin', async () => {
    stubPosition(33.5913, 130.3986);
    expect(await detectGpsPosition()).toEqual({ ok: true, lat: 33.5913, lng: 130.3986 });
  });

  it('asks for a hub when the position is outside both cities', async () => {
    stubPosition(37.5665, 126.978);
    expect(await detectGpsPosition()).toEqual({ ok: false, reason: 'outside_service_area' });
  });
});
