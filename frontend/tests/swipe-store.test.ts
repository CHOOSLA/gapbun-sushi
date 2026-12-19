import { fetchCandidates } from '@/entities/restaurant/api/candidatesApi';
import type { CandidateResponse } from '@/entities/restaurant/model/schema';
import { useSwipeStore } from '@/features/swipe-deck/model/useSwipeStore';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { makeCard } from './make-card';

vi.mock('@/entities/restaurant/api/candidatesApi', () => ({ fetchCandidates: vi.fn() }));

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

describe('useSwipeStore collecting the next area', () => {
  const fetchMock = vi.mocked(fetchCandidates);
  const store = () => useSwipeStore.getState();
  const deckIds = () => store().deck.map((c) => c.id);
  const requestedDepths = () => fetchMock.mock.calls.map(([params]) => params.depth ?? 0);
  const settle = () => new Promise((resolve) => setTimeout(resolve, 0));

  const found = (ids: string[], depth: number, remaining: number): CandidateResponse => ({
    dataMode: 'live',
    cacheHit: false,
    serverElapsedMs: 5,
    context: { lat: 33.5913, lng: 130.3986, radius: 800, mood: 'all' },
    depth,
    remaining,
    candidates: ids.map((id) => makeCard(id, id)),
  });

  /** 다음 요청을 응답 없이 붙잡아 두고, 원하는 때에 응답을 보낸다. */
  const holdNextRequest = () => {
    let answer: (response: CandidateResponse) => void = () => undefined;
    fetchMock.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          answer = resolve;
        })
    );
    return async (response: CandidateResponse) => {
      answer(response);
      await settle();
    };
  };

  beforeEach(() => {
    fetchMock.mockReset();
    useSwipeStore.setState(useSwipeStore.getInitialState(), true);
  });

  it('appends only new restaurants when three cards are left', async () => {
    fetchMock.mockResolvedValueOnce(found(['a', 'b', 'c', 'd', 'e'], 0, 1));
    await store().loadDeck();
    store().swipeLeft();
    expect(requestedDepths()).toEqual([0]);

    fetchMock.mockResolvedValueOnce(found(['x', 'a', 'b', 'c', 'd', 'e', 'y'], 1, 0));
    store().swipeLeft();
    await settle();

    expect(requestedDepths()).toEqual([0, 1]);
    expect(deckIds()).toEqual(['c', 'd', 'e', 'x', 'y']);
    expect(store()).toMatchObject({ depth: 1, remaining: 0, isCollecting: false });

    store().swipeLeft();
    store().swipeLeft();
    expect(requestedDepths()).toEqual([0, 1]);
  });

  it('collects one area per action and never two at once', async () => {
    fetchMock.mockResolvedValueOnce(found(['a', 'b'], 0, 3));
    const answer = holdNextRequest();
    await store().loadDeck();
    store().swipeLeft();
    expect(requestedDepths()).toEqual([0, 1]);

    await answer(found(['a', 'b', 'c'], 1, 2));
    expect(requestedDepths()).toEqual([0, 1]);

    fetchMock.mockResolvedValueOnce(found(['a', 'b', 'c', 'd'], 2, 1));
    store().swipeLeft();
    store().swipeLeft();
    expect(store()).toMatchObject({ phase: 'empty_deck', isCollecting: true });
    await settle();
    expect(requestedDepths()).toEqual([0, 1, 2]);
    expect(store()).toMatchObject({ phase: 'swiping', isCollecting: false });
    expect(deckIds()).toEqual(['d']);
  });

  it('waits for the user after an area without new restaurants', async () => {
    fetchMock.mockResolvedValueOnce(found(['a', 'b'], 0, 5));
    fetchMock.mockResolvedValueOnce(found(['a', 'b'], 1, 4));
    await store().loadDeck();
    await settle();
    store().swipeLeft();
    store().swipeLeft();
    expect(requestedDepths()).toEqual([0, 1]);
    expect(store()).toMatchObject({ phase: 'empty_deck', remaining: 4, isCollecting: false });

    fetchMock.mockResolvedValueOnce(found(['a', 'b', 'c', 'd'], 2, 3));
    await store().collectMore();
    expect(deckIds()).toEqual(['c', 'd']);

    // 새 식당을 찾았으므로 다시 자동으로 이어 간다
    fetchMock.mockResolvedValueOnce(found(['a', 'b', 'c', 'd', 'e'], 3, 2));
    store().swipeLeft();
    await settle();
    expect(requestedDepths()).toEqual([0, 1, 2, 3]);
    expect(deckIds()).toEqual(['d', 'e']);
  });

  it('keeps the cards after a failure and tries again only on request', async () => {
    fetchMock.mockResolvedValueOnce(found(['a', 'b', 'c'], 2, 4));
    fetchMock.mockRejectedValueOnce(new Error('검색 한도 초과'));
    await store().loadDeck();
    await settle();
    expect(deckIds()).toEqual(['a', 'b', 'c']);
    expect(store()).toMatchObject({
      phase: 'swiping',
      remaining: 4,
      isCollecting: false,
      collectError: '검색 한도 초과',
    });

    store().swipeLeft();
    store().swipeLeft();
    store().swipeLeft();
    expect(store().phase).toBe('empty_deck');
    expect(requestedDepths()).toEqual([0, 3]);

    fetchMock.mockResolvedValueOnce(found(['a', 'b', 'c', 'd'], 3, 3));
    await store().collectMore();
    expect(requestedDepths()).toEqual([0, 3, 3]);
    expect(store()).toMatchObject({ phase: 'swiping', collectError: null });
    expect(deckIds()).toEqual(['d']);
  });

  it('adds cards without leaving the selected restaurant', async () => {
    fetchMock.mockResolvedValueOnce(found(['a', 'b'], 0, 1));
    const answer = holdNextRequest();
    await store().loadDeck();
    store().swipeRight();
    await answer(found(['a', 'b', 'c'], 1, 0));

    expect(store().phase).toBe('matched');
    expect(store().selectedCandidate?.id).toBe('a');
    store().continueSwiping();
    expect(deckIds()).toEqual(['a', 'b', 'c']);
  });

  it('ignores an answer that arrives after the conditions changed', async () => {
    fetchMock.mockResolvedValueOnce(found(['a'], 0, 2));
    const answer = holdNextRequest();
    await store().loadDeck();

    fetchMock.mockResolvedValueOnce(found(['r1', 'r2', 'r3', 'r4'], 0, 2));
    await store().setMood('ramen');
    await answer(found(['a', 'late'], 1, 1));

    expect(deckIds()).toEqual(['r1', 'r2', 'r3', 'r4']);
    expect(store()).toMatchObject({ depth: 0, remaining: 2, isCollecting: false });
  });

  it('keeps passed restaurants out when widening the radius or lowering the quality floor', async () => {
    fetchMock.mockImplementation(async () => found(['a', 'b', 'c', 'd', 'e'], 0, 0));
    await store().loadDeck();
    store().swipeLeft();
    store().swipeLeft();

    await store().setRadiusStep('walk15');
    expect(deckIds()).toEqual(['c', 'd', 'e']);
    await store().reloadWithRelaxedQuality();
    expect(deckIds()).toEqual(['c', 'd', 'e']);
    store().undoLastPass();
    expect(deckIds()).toEqual(['b', 'c', 'd', 'e']);

    await store().setRadiusStep('walk5');
    expect(deckIds()).toEqual(['a', 'b', 'c', 'd', 'e']);
    store().swipeLeft();
    await store().setMood('sushi');
    expect(deckIds()).toEqual(['a', 'b', 'c', 'd', 'e']);
  });

  it('does not show a browser error message as it is', async () => {
    fetchMock.mockRejectedValueOnce(new TypeError('Failed to fetch'));
    await store().loadDeck();
    expect(store().phase).toBe('error');
    expect(store().errorMessage).toContain('네트워크 연결');
  });
});
