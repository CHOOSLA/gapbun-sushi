import { fetchCandidates } from '@/entities/restaurant/api/candidatesApi';
import {
  TOKYO_PRESETS_FALLBACK,
  type RestaurantCandidate,
  type SelectableMoodId,
  type TokyoPreset,
  type WalkingRadiusStep,
} from '@/entities/restaurant/model/schema';
import type { FallbackReason } from '@/features/location-context/model/useTokyoLocation';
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

  requirePreset: (reason: FallbackReason) => void;
  openPresetSheet: () => void;
  closePresetSheet: () => void;
  applyGpsLocation: (lat: number, lng: number) => Promise<void>;
  applyPresetLocation: (preset: TokyoPreset) => Promise<void>;
  loadDeck: (opts?: { relaxQuality?: boolean }) => Promise<void>;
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

const DEFAULT_SHINJUKU = TOKYO_PRESETS_FALLBACK[0];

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

  requirePreset: (reason) => {
    set({
      phase: 'preset_required',
      fallbackReason: reason,
      isPresetSheetOpen: true,
    });
  },

  openPresetSheet: () => set({ isPresetSheetOpen: true }),
  closePresetSheet: () => {
    const { phase } = get();
    if (phase !== 'preset_required') {
      set({ isPresetSheetOpen: false });
    }
  },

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

      const dismissedSet = new Set(dismissedIds);
      const filteredDeck = response.candidates.filter((c) => !dismissedSet.has(c.id));

      preloadUpcoming(filteredDeck);

      set({
        deck: filteredDeck,
        dataMode: response.dataMode,
        cacheHit: response.cacheHit,
        serverElapsedMs: response.serverElapsedMs,
        phase: filteredDeck.length > 0 ? 'swiping' : 'empty_deck',
      });
    } catch (err) {
      if (controller.signal.aborted) {
        return;
      }
      set({
        phase: 'error',
        errorMessage:
          err instanceof Error
            ? err.message
            : '네트워크 연결이 불안정합니다. 다시 시도해 주세요.',
      });
    }
  },

  setDeckForTest: (candidates) => {
    set({
      phase: candidates.length > 0 ? 'swiping' : 'empty_deck',
      deck: [...candidates],
      passedStack: [],
      dismissedIds: [],
      selectedCandidate: null,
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
    if (get().context.radiusStep === radiusStep && get().phase === 'swiping') {
      return;
    }
    set((state) => ({
      passedStack: [],
      dismissedIds: [],
      selectedCandidate: null,
      relaxQuality: false,
      context: { ...state.context, radiusStep },
    }));
    await get().loadDeck({ relaxQuality: false });
  },

  reloadWithRelaxedQuality: async () => {
    set({ passedStack: [], dismissedIds: [] });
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
