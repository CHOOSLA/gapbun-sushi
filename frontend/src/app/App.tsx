import { detectGpsPosition } from '@/features/location-context/model/currentLocation';
import { PresetPickerSheet } from '@/features/location-context/ui/PresetPickerSheet';
import { MoodRadiusBar } from '@/features/mood-filter/ui/MoodRadiusBar';
import { useSwipeStore } from '@/features/swipe-deck/model/useSwipeStore';
import { EmptyDeckState } from '@/features/swipe-deck/ui/EmptyDeckState';
import { MatchOverlay } from '@/features/swipe-deck/ui/MatchOverlay';
import { SwipeDeck } from '@/features/swipe-deck/ui/SwipeDeck';
import { ChevronDown, MapPin, RefreshCw } from 'lucide-react';
import { useEffect } from 'react';

export function App() {
  const phase = useSwipeStore((s) => s.phase);
  const context = useSwipeStore((s) => s.context);
  const dataMode = useSwipeStore((s) => s.dataMode);
  const serverElapsedMs = useSwipeStore((s) => s.serverElapsedMs);
  const errorMessage = useSwipeStore((s) => s.errorMessage);
  const isCollecting = useSwipeStore((s) => s.isCollecting);
  const applyGpsLocation = useSwipeStore((s) => s.applyGpsLocation);
  const requirePreset = useSwipeStore((s) => s.requirePreset);
  const openPresetSheet = useSwipeStore((s) => s.openPresetSheet);
  const loadDeck = useSwipeStore((s) => s.loadDeck);

  useEffect(() => {
    let mounted = true;
    void detectGpsPosition(4500).then((outcome) => {
      if (!mounted) {
        return;
      }
      if (outcome.ok) {
        void applyGpsLocation(outcome.lat, outcome.lng);
      } else {
        requirePreset(outcome.reason);
      }
    });
    return () => {
      mounted = false;
    };
  }, [applyGpsLocation, requirePreset]);

  // 마지막 카드까지 넘겼는데 다음 구역을 아직 조회하는 중이면 덱 소진 화면 대신 기다리게 한다
  const isWaitingForMore = phase === 'empty_deck' && isCollecting;

  return (
    <div className="mx-auto flex h-dvh w-full max-w-md flex-col justify-between bg-[#FAF9F6] px-4 pb-4 pt-3.5 text-zinc-900">
      {/* Header */}
      <header className="flex shrink-0 flex-col gap-2.5">
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-baseline gap-2">
            <span className="text-base font-extrabold tracking-tight text-zinc-900">
              갑분스시
            </span>
            {dataMode === 'mock' && (
              <span
                title="실시간 장소 API 연동 전 내장 거점 시드로 동작합니다"
                className="rounded border border-zinc-300 bg-zinc-100 px-1.5 py-0.5 text-[10px] font-semibold text-zinc-600"
              >
                시드 데이터
              </span>
            )}
          </div>

          <div className="flex items-center gap-1.5">
            {serverElapsedMs !== null && (
              <span
                title="서버 캐시 및 공간 쿼리 응답 시간"
                className="hidden rounded border border-zinc-200 bg-white px-2 py-1 text-[10px] font-medium tabular-nums text-zinc-500 sm:inline-flex"
              >
                {serverElapsedMs}ms
              </span>
            )}
            <button
              type="button"
              onClick={openPresetSheet}
              className="inline-flex items-center gap-1 rounded-full border border-zinc-300 bg-white px-3 py-1.5 text-xs font-semibold text-zinc-800 transition hover:border-zinc-400 active:scale-95"
            >
              <MapPin className="h-3.5 w-3.5 text-zinc-600" />
              <span className="max-w-[125px] truncate">{context.label}</span>
              <ChevronDown className="h-3.5 w-3.5 text-zinc-400" />
            </button>
          </div>
        </div>

        <MoodRadiusBar />
      </header>

      {/* Main Decision Viewport */}
      <main className="my-3 min-h-0 flex-1">
        {(phase === 'locating' || phase === 'loading_deck' || isWaitingForMore) && (
          <div className="flex h-full w-full flex-col items-center justify-center rounded-2xl border border-zinc-200 bg-white p-6 text-center">
            <div className="h-7 w-7 animate-spin rounded-full border-2 border-zinc-900 border-t-transparent" />
            <p className="mt-4 text-sm font-semibold text-zinc-900">
              {phase === 'locating'
                ? '현재 위치 확인 중'
                : '영업 중인 주변 식당 조회 중'}
            </p>
            <p className="mt-1 text-xs text-zinc-500">
              브레이크 타임 및 영업 종료 매장은 제외됩니다
            </p>
          </div>
        )}

        {phase === 'preset_required' && (
          <div className="flex h-full w-full flex-col items-center justify-center rounded-2xl border border-zinc-200 bg-white p-6 text-center">
            <p className="text-sm font-semibold text-zinc-800">
              탐색할 기준 거점을 선택해 주세요
            </p>
            <button
              type="button"
              onClick={openPresetSheet}
              className="mt-4 rounded-xl bg-zinc-900 px-5 py-2.5 text-xs font-semibold text-white"
            >
              거점 선택
            </button>
          </div>
        )}

        {(phase === 'swiping' || phase === 'matched') && <SwipeDeck />}

        {phase === 'empty_deck' && !isWaitingForMore && <EmptyDeckState />}

        {phase === 'error' && (
          <div className="flex h-full w-full flex-col items-center justify-center rounded-2xl border border-zinc-200 bg-white p-6 text-center">
            <p className="text-sm font-semibold text-red-700">
              {errorMessage ?? '식당 정보를 불러오지 못했습니다.'}
            </p>
            <button
              type="button"
              onClick={() => void loadDeck()}
              className="mt-4 inline-flex items-center gap-1.5 rounded-xl bg-zinc-900 px-5 py-2.5 text-xs font-semibold text-white transition hover:bg-zinc-800"
            >
              <RefreshCw className="h-3.5 w-3.5" />
              다시 시도
            </button>
          </div>
        )}
      </main>

      <MatchOverlay />
      <PresetPickerSheet />
    </div>
  );
}
