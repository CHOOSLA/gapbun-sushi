import { fetchCandidates } from '@/entities/restaurant/api/candidatesApi';
import {
  HUB_PRESETS_FALLBACK,
  WALKING_RADIUS_META,
  type HubPreset,
  type RestaurantCandidate,
  type SelectableMoodId,
  type WalkingRadiusStep,
} from '@/entities/restaurant/model/schema';
import type { FallbackReason } from '@/features/location-context/model/currentLocation';
import { preloadCandidateImages } from '@/shared/lib/preloadImages';
import { create } from 'zustand';

export type SessionPhase =
  | 'locating'
  | 'preset_required'
  | 'loading_deck'
  | 'swiping'
  | 'matched'
  | 'empty_deck'
  | 'error';

export interface LocationContext {
  source: 'gps' | 'preset';
  presetId?: string;
  label: string;
  lat: number;
  lng: number;
  radiusStep: WalkingRadiusStep;
  mood: SelectableMoodId;
}

export interface SwipeSessionStore {
  phase: SessionPhase;
  fallbackReason: FallbackReason | null;
  isPresetSheetOpen: boolean;
  context: LocationContext;
  deck: RestaurantCandidate[];
  passedStack: RestaurantCandidate[];
  dismissedIds: string[];
  selectedCandidate: RestaurantCandidate | null;
  dataMode: 'live' | 'mock';
  cacheHit: boolean;
  serverElapsedMs: number | null;
  relaxQuality: boolean;
  errorMessage: string | null;
  /** 반경 안의 구역 가운데 이어서 조회한 수와 남은 수 */
  depth: number;
  remaining: number;
  isCollecting: boolean;
  /** 직전 구역에서 새 식당을 찾지 못했거나 조회에 실패하면 false. 사용자가 직접 요청할 때까지 자동으로 조회하지 않는다 */
  canAutoCollect: boolean;
  collectError: string | null;

  requirePreset: (reason: FallbackReason) => void;
  openPresetSheet: () => void;
  closePresetSheet: () => void;
  applyGpsLocation: (lat: number, lng: number) => Promise<void>;
  applyPresetLocation: (preset: HubPreset) => Promise<void>;
  loadDeck: (opts?: { relaxQuality?: boolean }) => Promise<void>;
  collectMore: () => Promise<void>;
  setDeckForTest: (candidates: RestaurantCandidate[]) => void;
  swipeLeft: () => void;
  swipeRight: () => void;
  undoLastPass: () => void;
  continueSwiping: () => void;
  setMood: (mood: SelectableMoodId) => Promise<void>;
  setRadiusStep: (radiusStep: WalkingRadiusStep) => Promise<void>;
  reloadWithRelaxedQuality: () => Promise<void>;
  replayPassedCards: () => void;
}

const DEFAULT_SHINJUKU = HUB_PRESETS_FALLBACK[0];

// 남은 카드가 이만큼 이하가 되면 다음 구역을 이어서 조회한다
const LOW_DECK_SIZE = 3;

let activeAbortController: AbortController | null = null;

function preloadUpcoming(deck: ReadonlyArray<RestaurantCandidate>) {
  const urls: string[] = [];
  for (const card of deck.slice(0, 3)) {
    if (card.photos[0]) {
      urls.push(card.photos[0]);
    }
  }
  preloadCandidateImages(urls);
}

/** 사용자의 조작 한 번에 한 번만 부른다. 조회가 끝난 뒤 스스로 되풀이하면 호출 비용이 계속 든다. */
function collectWhenLow({ deck, canAutoCollect, collectMore }: SwipeSessionStore) {
  if (deck.length <= LOW_DECK_SIZE && canAutoCollect) {
    void collectMore();
  }
}

/** 브라우저나 응답 검증이 만든 영문 오류는 화면에 그대로 내보내지 않는다. */
function toFailureMessage(err: unknown): string {
  return err instanceof Error && err.name === 'Error'
    ? err.message
    : '네트워크 연결이 불안정합니다. 다시 시도해 주세요.';
}

export const useSwipeStore = create<SwipeSessionStore>((set, get) => ({
  phase: 'locating',
  fallbackReason: null,
  isPresetSheetOpen: false,
  context: {
    source: 'preset',
    presetId: DEFAULT_SHINJUKU.id,
    label: DEFAULT_SHINJUKU.label,
    lat: DEFAULT_SHINJUKU.lat,
    lng: DEFAULT_SHINJUKU.lng,
    radiusStep: 'walk10',
    mood: 'all',
  },
  deck: [],
  passedStack: [],
  dismissedIds: [],
  selectedCandidate: null,
  dataMode: 'mock',
  cacheHit: false,
  serverElapsedMs: null,
  relaxQuality: false,
  errorMessage: null,
  depth: 0,
  remaining: 0,
  isCollecting: false,
  canAutoCollect: true,
  collectError: null,

  requirePreset: (reason) => {
    set({
      phase: 'preset_required',
      fallbackReason: reason,
      isPresetSheetOpen: true,
    });
  },

  openPresetSheet: () => set({ isPresetSheetOpen: true }),
  closePresetSheet: () => set({ isPresetSheetOpen: false }),

  applyGpsLocation: async (lat, lng) => {
    set((state) => ({
      fallbackReason: null,
      isPresetSheetOpen: false,
      passedStack: [],
      dismissedIds: [],
      selectedCandidate: null,
      relaxQuality: false,
      context: {
        ...state.context,
        source: 'gps',
        presetId: undefined,
        label: '내 현재 위치',
        lat,
        lng,
      },
    }));
    await get().loadDeck({ relaxQuality: false });
  },

  applyPresetLocation: async (preset) => {
    set((state) => ({
      fallbackReason: null,
      isPresetSheetOpen: false,
      passedStack: [],
      dismissedIds: [],
      selectedCandidate: null,
      relaxQuality: false,
      context: {
        ...state.context,
        source: 'preset',
        presetId: preset.id,
        label: `${preset.label} 주변`,
        lat: preset.lat,
        lng: preset.lng,
      },
    }));
    await get().loadDeck({ relaxQuality: false });
  },

  loadDeck: async (opts) => {
    if (activeAbortController) {
      activeAbortController.abort();
    }
    const controller = new AbortController();
    activeAbortController = controller;

    const relaxQuality = opts?.relaxQuality ?? get().relaxQuality;
    const { context, dismissedIds } = get();

    set({
      phase: 'loading_deck',
      errorMessage: null,
      relaxQuality,
      selectedCandidate: null,
      remaining: 0,
      isCollecting: false,
      canAutoCollect: true,
      collectError: null,
    });

    try {
      const response = await fetchCandidates({
        lat: context.lat,
        lng: context.lng,
        radiusStep: context.radiusStep,
        mood: context.mood,
        relaxQuality,
        signal: controller.signal,
      });
      if (controller.signal.aborted) {
        return;
      }

      const dismissedSet = new Set(dismissedIds);
      const filteredDeck = response.candidates.filter((c) => !dismissedSet.has(c.id));

      preloadUpcoming(filteredDeck);

      set({
        deck: filteredDeck,
        dataMode: response.dataMode,
        cacheHit: response.cacheHit,
        serverElapsedMs: response.serverElapsedMs,
        depth: response.depth,
        remaining: response.remaining,
        phase: filteredDeck.length > 0 ? 'swiping' : 'empty_deck',
      });
      collectWhenLow(get());
    } catch (err) {
      if (controller.signal.aborted) {
        return;
      }
      set({ phase: 'error', errorMessage: toFailureMessage(err) });
    }
  },

  collectMore: async () => {
    const { context, relaxQuality, depth, remaining, isCollecting } = get();
    if (remaining === 0 || isCollecting) {
      return;
    }
    const controller = new AbortController();
    activeAbortController = controller;
    set({ isCollecting: true, collectError: null });

    try {
      const response = await fetchCandidates({
        lat: context.lat,
        lng: context.lng,
        radiusStep: context.radiusStep,
        mood: context.mood,
        relaxQuality,
        depth: depth + 1,
        signal: controller.signal,
      });
      if (controller.signal.aborted) {
        return;
      }

      const { deck, dismissedIds, phase } = get();
      const knownIds = new Set([...dismissedIds, ...deck.map((c) => c.id)]);
      const newCards = response.candidates.filter((c) => !knownIds.has(c.id));
      const nextDeck = [...deck, ...newCards];

      preloadUpcoming(nextDeck);

      set({
        deck: nextDeck,
        depth: response.depth,
        remaining: response.remaining,
        isCollecting: false,
        canAutoCollect: newCards.length > 0,
        phase: phase === 'empty_deck' && nextDeck.length > 0 ? 'swiping' : phase,
      });
    } catch (err) {
      if (controller.signal.aborted) {
        return;
      }
      set({ isCollecting: false, canAutoCollect: false, collectError: toFailureMessage(err) });
    }
  },

  setDeckForTest: (candidates) => {
    set({
      phase: candidates.length > 0 ? 'swiping' : 'empty_deck',
      deck: [...candidates],
      passedStack: [],
      dismissedIds: [],
      selectedCandidate: null,
      depth: 0,
      remaining: 0,
      isCollecting: false,
      canAutoCollect: true,
      collectError: null,
    });
  },

  swipeLeft: () => {
    const { deck, passedStack, dismissedIds } = get();
    if (deck.length === 0) {
      return;
    }
    const [current, ...rest] = deck;
    preloadUpcoming(rest);
    set({
      deck: rest,
      passedStack: [...passedStack, current],
      dismissedIds: dismissedIds.includes(current.id)
        ? dismissedIds
        : [...dismissedIds, current.id],
      phase: rest.length > 0 ? 'swiping' : 'empty_deck',
    });
    collectWhenLow(get());
  },

  swipeRight: () => {
    const { deck } = get();
    if (deck.length === 0) {
      return;
    }
    set({
      selectedCandidate: deck[0],
      phase: 'matched',
    });
  },

  undoLastPass: () => {
    const { passedStack, deck, dismissedIds } = get();
    if (passedStack.length === 0) {
      return;
    }
    const restored = passedStack[passedStack.length - 1];
    const nextStack = passedStack.slice(0, -1);
    set({
      deck: [restored, ...deck],
      passedStack: nextStack,
      dismissedIds: dismissedIds.filter((id) => id !== restored.id),
      selectedCandidate: null,
      phase: 'swiping',
    });
  },

  continueSwiping: () => {
    const { deck } = get();
    set({
      selectedCandidate: null,
      phase: deck.length > 0 ? 'swiping' : 'empty_deck',
    });
  },

  setMood: async (mood) => {
    if (get().context.mood === mood && get().phase === 'swiping') {
      return;
    }
    set((state) => ({
      passedStack: [],
      dismissedIds: [],
      selectedCandidate: null,
      relaxQuality: false,
      context: { ...state.context, mood },
    }));
    await get().loadDeck({ relaxQuality: false });
  },

  setRadiusStep: async (radiusStep) => {
    const previousStep = get().context.radiusStep;
    if (previousStep === radiusStep && get().phase === 'swiping') {
      return;
    }
    // 반경을 넓히는 것은 이어서 더 보겠다는 뜻이므로 이미 넘긴 식당을 다시 내보내지 않는다
    const isWider =
      WALKING_RADIUS_META[radiusStep].meters > WALKING_RADIUS_META[previousStep].meters;
    set((state) => ({
      passedStack: isWider ? state.passedStack : [],
      dismissedIds: isWider ? state.dismissedIds : [],
      selectedCandidate: null,
      relaxQuality: false,
      context: { ...state.context, radiusStep },
    }));
    await get().loadDeck({ relaxQuality: false });
  },

  reloadWithRelaxedQuality: async () => {
    await get().loadDeck({ relaxQuality: true });
  },

  replayPassedCards: () => {
    const { passedStack, deck } = get();
    if (passedStack.length === 0) {
      return;
    }
    const restoredAll = [...passedStack, ...deck];
    set({
      deck: restoredAll,
      passedStack: [],
      dismissedIds: [],
      phase: 'swiping',
    });
  },
}));
