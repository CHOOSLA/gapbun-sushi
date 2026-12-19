import { useSwipeStore } from '@/features/swipe-deck/model/useSwipeStore';
import { ArrowUpRight, Clock, Footprints, MapPin } from 'lucide-react';
import { useEffect, useId, useRef } from 'react';

export function MatchOverlay() {
  const selected = useSwipeStore((s) => s.selectedCandidate);
  const phase = useSwipeStore((s) => s.phase);
  const continueSwiping = useSwipeStore((s) => s.continueSwiping);
  const dialogRef = useRef<HTMLDialogElement | null>(null);
  const titleId = useId();

  const isOpen = phase === 'matched' && selected !== null;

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

  useEffect(() => {
    const dialog = dialogRef.current;
    if (!dialog || !isOpen) {
      return;
    }
    let pressedOutside = false;
    const isOutside = (e: PointerEvent) => {
      const r = dialog.getBoundingClientRect();
      return (
        e.clientX < r.left ||
        e.clientX > r.right ||
        e.clientY < r.top ||
        e.clientY > r.bottom
      );
    };
    const onDown = (e: PointerEvent) => {
      pressedOutside = isOutside(e);
    };
    const onUp = (e: PointerEvent) => {
      if (pressedOutside && isOutside(e)) {
        dialog.close();
      }
    };
    dialog.addEventListener('pointerdown', onDown);
    dialog.addEventListener('pointerup', onUp);
    return () => {
      dialog.removeEventListener('pointerdown', onDown);
      dialog.removeEventListener('pointerup', onUp);
    };
  }, [isOpen]);

  return (
    <dialog
      ref={dialogRef}
      aria-labelledby={titleId}
      onClose={() => {
        if (dialogRef.current) {
          dialogRef.current.returnValue = '';
        }
        continueSwiping();
      }}
      {...({ closedby: 'any' } as Record<string, string>)}
      className="m-auto w-[calc(100%-2rem)] max-w-sm rounded-2xl border border-zinc-200 bg-white p-0 text-zinc-900 shadow-2xl open:flex open:flex-col"
    >
      {selected && (
        <div className="flex flex-col overflow-hidden">
          <div className="relative h-44 w-full bg-zinc-100">
            <img
              src={selected.photos[0]}
              alt={selected.name}
              fetchPriority="low"
              className="h-full w-full object-cover"
            />
            <span className="absolute left-4 top-4 rounded-md bg-zinc-900/90 px-2.5 py-1 text-[11px] font-semibold tracking-wide text-white">
              선택한 식당
            </span>
          </div>

          <div className="flex flex-col gap-3.5 p-5">
            <div>
              <p className="text-xs font-medium text-zinc-500">
                {selected.categoryLabel}
                {selected.priceLabel ? ` / ${selected.priceLabel}` : ''}
              </p>
              <h1 id={titleId} className="mt-1 text-lg font-bold leading-snug text-zinc-900">
                {selected.name}
              </h1>
              {selected.localName !== selected.name && (
                <div className="mt-2 rounded-lg border border-zinc-200 bg-zinc-50 px-3 py-2 text-xs">
                  <span className="text-zinc-500">현지 상호명: </span>
                  <strong className="font-semibold text-zinc-900">{selected.localName}</strong>
                </div>
              )}
            </div>

            <div className="flex flex-wrap gap-2 text-xs tabular-nums">
              <span className="inline-flex items-center gap-1 rounded-md bg-zinc-100 px-2.5 py-1 font-medium text-zinc-800">
                <Footprints className="h-3.5 w-3.5" />
                도보 약 {selected.walkingMinutes}분 ({selected.distanceMeters}m)
              </span>
              {selected.closesAtLabel && (
                <span
                  className={`inline-flex items-center gap-1 rounded-md px-2.5 py-1 font-medium ${
                    selected.isClosingSoon
                      ? 'border border-amber-300 bg-amber-50 text-amber-900'
                      : 'bg-zinc-100 text-zinc-700'
                  }`}
                >
                  <Clock className="h-3.5 w-3.5" />
                  {selected.closesAtLabel}
                </span>
              )}
            </div>

            <p className="flex items-start gap-1.5 text-xs text-zinc-500">
              <MapPin className="mt-0.5 h-3.5 w-3.5 shrink-0 text-zinc-400" />
              <span>{selected.shortAddress}</span>
            </p>

            <div className="mt-1 flex flex-col gap-2">
              <a
                href={selected.googleMapsDirectionsUrl}
                target="_blank"
                rel="noopener noreferrer"
                autoFocus
                className="flex w-full items-center justify-center gap-1.5 rounded-xl bg-zinc-900 px-4 py-3 text-sm font-semibold text-white transition hover:bg-zinc-800 active:scale-[0.99]"
              >
                구글맵 도보 길찾기 시작
                <ArrowUpRight className="h-4 w-4" />
              </a>

              <form method="dialog">
                <button
                  type="submit"
                  value="keep-swiping"
                  className="w-full rounded-xl border border-zinc-200 bg-white px-4 py-2.5 text-xs font-semibold text-zinc-600 transition hover:bg-zinc-50"
                >
                  목록으로 돌아가기
                </button>
              </form>
            </div>
          </div>
        </div>
      )}
    </dialog>
  );
}
