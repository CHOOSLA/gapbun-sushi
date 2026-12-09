import { isWithinTokyoBounds } from '@/features/location-context/model/useTokyoLocation';
import { describe, expect, it } from 'vitest';

describe('isWithinTokyoBounds', () => {
  it('accepts Shinjuku, Shibuya, Ginza, and Asakusa coordinates', () => {
    expect(isWithinTokyoBounds(35.6896, 139.7006)).toBe(true);
    expect(isWithinTokyoBounds(35.658, 139.7016)).toBe(true);
    expect(isWithinTokyoBounds(35.7111, 139.7964)).toBe(true);
  });

  it('rejects Seoul / Korea coordinates to trigger Tokyo hub preset picker', () => {
    expect(isWithinTokyoBounds(37.5665, 126.978)).toBe(false);
    expect(isWithinTokyoBounds(35.1796, 129.0756)).toBe(false);
  });
});
