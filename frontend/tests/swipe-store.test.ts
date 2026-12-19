import type { RestaurantCandidate } from '@/entities/restaurant/model/schema';
import { useSwipeStore } from '@/features/swipe-deck/model/useSwipeStore';
import { beforeEach, describe, expect, it } from 'vitest';

const makeCard = (id: string, name: string): RestaurantCandidate => ({
  id,
  name,
  localName: name,
  category: 'ramen',
  categoryLabel: '라멘/면',
  location: { lat: 35.6896, lng: 139.7006 },
  distanceMeters: 350,
  walkingMinutes: 6,
  photos: ['/api/v1/photos?ref=mock%2Framen%2F1&w=720'],
  rating: 4.3,
  userRatingCount: 520,
  priceLabel: '¥1,000~1,500',
  isOpenNow: true,
  closesAtIso: null,
  closesAtLabel: '23:00 마감',
  isClosingSoon: false,
  googleMapsDirectionsUrl:
    'https://www.google.com/maps/dir/?api=1&destination=35.6896,139.7006&travelmode=walking',
  shortAddress: 'Shinjuku',
});

describe('useSwipeStore session state machine', () => {
  const cardA = makeCard('place-a', '풍운아 라멘');
  const cardB = makeCard('place-b', '히마와리 스시');
  const cardC = makeCard('place-c', '규카츠 모토무라');

  beforeEach(() => {
    useSwipeStore.getState().setDeckForTest([cardA, cardB, cardC]);
  });

  it('moves passed card to LIFO passedStack and restores it on undoLastPass', () => {
    useSwipeStore.getState().swipeLeft();
    expect(useSwipeStore.getState().deck.map((c) => c.id)).toEqual([
      'place-b',
      'place-c',
    ]);
    expect(useSwipeStore.getState().dismissedIds).toContain('place-a');

    useSwipeStore.getState().swipeLeft();
    expect(useSwipeStore.getState().deck.map((c) => c.id)).toEqual(['place-c']);

    useSwipeStore.getState().undoLastPass();
    expect(useSwipeStore.getState().deck[0].id).toBe('place-b');
    expect(useSwipeStore.getState().dismissedIds).not.toContain('place-b');
  });

  it('transitions to matched on swipeRight and returns to deck on continueSwiping', () => {
    useSwipeStore.getState().swipeRight();
    expect(useSwipeStore.getState().phase).toBe('matched');
    expect(useSwipeStore.getState().selectedCandidate?.id).toBe('place-a');

    useSwipeStore.getState().continueSwiping();
    expect(useSwipeStore.getState().phase).toBe('swiping');
    expect(useSwipeStore.getState().selectedCandidate).toBeNull();
  });

  it('transitions to empty_deck when all cards are passed and allows replay', () => {
    useSwipeStore.getState().swipeLeft();
    useSwipeStore.getState().swipeLeft();
    useSwipeStore.getState().swipeLeft();

    expect(useSwipeStore.getState().phase).toBe('empty_deck');
    expect(useSwipeStore.getState().deck).toHaveLength(0);

    useSwipeStore.getState().replayPassedCards();
    expect(useSwipeStore.getState().phase).toBe('swiping');
    expect(useSwipeStore.getState().deck).toHaveLength(3);
  });

  it('lets the hub sheet reopen after it was closed before a hub was chosen', () => {
    useSwipeStore.getState().requirePreset('outside_service_area');

    useSwipeStore.getState().closePresetSheet();
    expect(useSwipeStore.getState().isPresetSheetOpen).toBe(false);
    expect(useSwipeStore.getState().phase).toBe('preset_required');

    useSwipeStore.getState().openPresetSheet();
    expect(useSwipeStore.getState().isPresetSheetOpen).toBe(true);
  });
});
