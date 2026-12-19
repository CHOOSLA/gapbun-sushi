const SERVICE_AREAS = [
  // 도쿄 23구
  { minLat: 35.5, maxLat: 35.85, minLng: 139.5, maxLng: 139.95 },
  // 후쿠오카 시내, 후쿠오카 공항, 다자이후
  { minLat: 33.48, maxLat: 33.72, minLng: 130.25, maxLng: 130.56 },
] as const;

export type FallbackReason =
  | 'permission_denied'
  | 'timeout_or_unavailable'
  | 'outside_service_area'
  | 'manual';

export function isWithinServiceArea(lat: number, lng: number): boolean {
  return SERVICE_AREAS.some(
    (area) =>
      lat >= area.minLat && lat <= area.maxLat && lng >= area.minLng && lng <= area.maxLng
  );
}

export type GeolocationOutcome =
  | { ok: true; lat: number; lng: number }
  | { ok: false; reason: FallbackReason };

export function detectGpsPosition(timeoutMs = 5000): Promise<GeolocationOutcome> {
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
        if (!isWithinServiceArea(latitude, longitude)) {
          finish({ ok: false, reason: 'outside_service_area' });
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
