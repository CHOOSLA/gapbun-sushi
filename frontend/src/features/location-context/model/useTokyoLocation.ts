export const TOKYO_BOUNDS = {
  minLat: 35.5,
  maxLat: 35.85,
  minLng: 139.5,
  maxLng: 139.95,
} as const;

export type FallbackReason =
  | 'permission_denied'
  | 'timeout_or_unavailable'
  | 'outside_tokyo'
  | 'manual';

export function isWithinTokyoBounds(lat: number, lng: number): boolean {
  return (
    Number.isFinite(lat) &&
    Number.isFinite(lng) &&
    lat >= TOKYO_BOUNDS.minLat &&
    lat <= TOKYO_BOUNDS.maxLat &&
    lng >= TOKYO_BOUNDS.minLng &&
    lng <= TOKYO_BOUNDS.maxLng
  );
}

export type GeolocationOutcome =
  | { ok: true; lat: number; lng: number }
  | { ok: false; reason: FallbackReason };

export function detectTokyoGpsPosition(timeoutMs = 5000): Promise<GeolocationOutcome> {
  return new Promise((resolve) => {
    if (typeof navigator === 'undefined' || !('geolocation' in navigator)) {
      resolve({ ok: false, reason: 'timeout_or_unavailable' });
      return;
    }

    let settled = false;
    const finish = (outcome: GeolocationOutcome) => {
      if (!settled) {
        settled = true;
        resolve(outcome);
      }
    };

    const timer = globalThis.setTimeout(() => {
      finish({ ok: false, reason: 'timeout_or_unavailable' });
    }, timeoutMs);

    // Stage 1: Fast cell/Wi-Fi cached fix (maximumAge: 120s, enableHighAccuracy: false)
    // Eliminates 3-5s urban canyon satellite cold lock in Shinjuku/Ginza
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        globalThis.clearTimeout(timer);
        const { latitude, longitude } = pos.coords;
        if (!isWithinTokyoBounds(latitude, longitude)) {
          finish({ ok: false, reason: 'outside_tokyo' });
          return;
        }
        finish({ ok: true, lat: latitude, lng: longitude });
      },
      (err) => {
        globalThis.clearTimeout(timer);
        if (err.code === 1) {
          finish({ ok: false, reason: 'permission_denied' });
        } else {
          finish({ ok: false, reason: 'timeout_or_unavailable' });
        }
      },
      {
        enableHighAccuracy: false,
        maximumAge: 120_000,
        timeout: timeoutMs,
      }
    );
  });
}
