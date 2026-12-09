import { fetchTokyoPresets } from '@/entities/restaurant/api/candidatesApi';
import {
  TOKYO_PRESETS_FALLBACK,
  type TokyoPreset,
} from '@/entities/restaurant/model/schema';
import {
  detectTokyoGpsPosition,
  type FallbackReason,
} from '@/features/location-context/model/useTokyoLocation';
import { useSwipeStore } from '@/features/swipe-deck/model/useSwipeStore';
import { LocateFixed, MapPin, X } from 'lucide-react';
import { useEffect, useId, useRef, useState } from 'react';

const REASON_MESSAGES: Record<FallbackReason, { title: string; desc: string }> = {
  outside_tokyo: {
    title: '도쿄 외 지역 접속',
    desc: '현재 좌표가 도쿄 권역 외부입니다. 탐색할 도쿄 기준 거점을 선택해 주세요.',
  },
  permission_denied: {
    title: '도쿄 기준 거점 선택',
    desc: '위치 권한 없이 가까운 역을 선택해 주변 영업 중 매장을 바로 조회할 수 있습니다.',
  },
  timeout_or_unavailable: {
    title: '위치 신호 확인 지연',
    desc: '실내 또는 지하 환경일 경우 가까운 도쿄 거점을 선택해 즉시 조회할 수 있습니다.',
  },
  manual: {
    title: '탐색 거점 변경',
    desc: '선택한 역을 기준으로 도보 반경 내 영업 중인 식당 목록을 다시 불러옵니다.',
  },
};

export function PresetPickerSheet() {
  const isOpen = useSwipeStore((s) => s.isPresetSheetOpen);
  const phase = useSwipeStore((s) => s.phase);
  const fallbackReason = useSwipeStore((s) => s.fallbackReason);
  const activePresetId = useSwipeStore((s) => s.context.presetId);
  const applyPresetLocation = useSwipeStore((s) => s.applyPresetLocation);
  const applyGpsLocation = useSwipeStore((s) => s.applyGpsLocation);
  const closePresetSheet = useSwipeStore((s) => s.closePresetSheet);
  const requirePreset = useSwipeStore((s) => s.requirePreset);

  const [presets, setPresets] = useState<ReadonlyArray<TokyoPreset>>(
    TOKYO_PRESETS_FALLBACK
  );
  const [locatingGps, setLocatingGps] = useState(false);

  const dialogRef = useRef<HTMLDialogElement | null>(null);
  const titleId = useId();
  const canDismiss = phase !== 'preset_required';

  useEffect(() => {
    void fetchTokyoPresets().then(setPresets);
  }, []);

  useEffect(() => {
    const dialog = dialogRef.current;
    if (!dialog) {
      return;
    }
    if (isOpen && !dialog.open) {
      dialog.showModal();
    } else if (!isOpen && dialog.open) {
      dialog.close();
    }
  }, [isOpen]);

  const handleRetryGps = async () => {
    setLocatingGps(true);
    const outcome = await detectTokyoGpsPosition(4500);
    setLocatingGps(false);
    if (outcome.ok) {
      await applyGpsLocation(outcome.lat, outcome.lng);
    } else {
      requirePreset(outcome.reason);
    }
  };

  const copy = REASON_MESSAGES[fallbackReason ?? 'manual'];

  return (
    <dialog
      ref={dialogRef}
      aria-labelledby={titleId}
      onCancel={(e) => {
        if (!canDismiss) {
          e.preventDefault();
        }
      }}
      onClose={() => {
        if (canDismiss) {
          closePresetSheet();
        }
      }}
      className="m-auto w-[calc(100%-1.75rem)] max-w-sm rounded-2xl border border-zinc-200 bg-white p-5 text-zinc-900 shadow-2xl open:flex open:flex-col"
    >
      <div className="flex items-start justify-between gap-3">
        <div>
          <h1 id={titleId} className="text-base font-bold text-zinc-900">
            {copy.title}
          </h1>
          <p className="mt-1 text-xs leading-relaxed text-zinc-500">{copy.desc}</p>
        </div>
        {canDismiss && (
          <form method="dialog">
            <button
              type="submit"
              aria-label="거점 선택 닫기"
              className="rounded-lg border border-zinc-200 p-1.5 text-zinc-500 hover:bg-zinc-100 hover:text-zinc-800"
            >
              <X className="h-4 w-4" />
            </button>
          </form>
        )}
      </div>

      <div className="mt-4 grid grid-cols-2 gap-2">
        {presets.map((preset, idx) => {
          const isCurrent = activePresetId === preset.id;
          return (
            <button
              key={preset.id}
              type="button"
              autoFocus={idx === 0}
              onClick={() => void applyPresetLocation(preset)}
              className={`flex flex-col items-start rounded-xl border p-3 text-left transition active:scale-[0.98] ${
                isCurrent
                  ? 'border-zinc-900 bg-zinc-900 text-white'
                  : 'border-zinc-200 bg-zinc-50/70 text-zinc-900 hover:border-zinc-400 hover:bg-white'
              }`}
            >
              <span className="inline-flex items-center gap-1 text-sm font-bold">
                <MapPin
                  className={`h-3.5 w-3.5 ${isCurrent ? 'text-white' : 'text-zinc-500'}`}
                />
                {preset.label}
              </span>
              <span
                className={`mt-0.5 text-[11px] ${
                  isCurrent ? 'text-zinc-300' : 'text-zinc-500'
                }`}
              >
                {preset.subLabel}
              </span>
            </button>
          );
        })}
      </div>

      <button
        type="button"
        onClick={() => void handleRetryGps()}
        disabled={locatingGps}
        className="mt-3 flex w-full items-center justify-center gap-1.5 rounded-xl border border-zinc-200 bg-white px-4 py-2.5 text-xs font-semibold text-zinc-700 transition hover:bg-zinc-50 disabled:opacity-50"
      >
        <LocateFixed className="h-3.5 w-3.5 text-zinc-600" />
        {locatingGps ? '현재 GPS 위치 확인 중...' : '도쿄 현지 내 GPS 위치로 조회'}
      </button>
    </dialog>
  );
}
