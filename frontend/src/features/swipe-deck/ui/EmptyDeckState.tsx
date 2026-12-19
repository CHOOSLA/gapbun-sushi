import { WALKING_RADIUS_META } from '@/entities/restaurant/model/schema';
import { useSwipeStore } from '@/features/swipe-deck/model/useSwipeStore';
import { Compass, Plus, RefreshCw, RotateCcw } from 'lucide-react';

const PRIMARY_BUTTON =
  'flex w-full items-center justify-center gap-1.5 rounded-xl bg-zinc-900 px-4 py-3 text-xs font-semibold text-white transition hover:bg-zinc-800';
const SECONDARY_BUTTON =
  'flex w-full items-center justify-center gap-1.5 rounded-xl border border-zinc-300 bg-white px-4 py-2.5 text-xs font-semibold text-zinc-800 transition hover:bg-zinc-50';

export function EmptyDeckState() {
  const context = useSwipeStore((s) => s.context);
  const passedCount = useSwipeStore((s) => s.passedStack.length);
  const relaxQuality = useSwipeStore((s) => s.relaxQuality);
  const depth = useSwipeStore((s) => s.depth);
  const remaining = useSwipeStore((s) => s.remaining);
  const collectError = useSwipeStore((s) => s.collectError);
  const collectMore = useSwipeStore((s) => s.collectMore);
  const setRadiusStep = useSwipeStore((s) => s.setRadiusStep);
  const setMood = useSwipeStore((s) => s.setMood);
  const replayPassedCards = useSwipeStore((s) => s.replayPassedCards);
  const undoLastPass = useSwipeStore((s) => s.undoLastPass);
  const reloadWithRelaxedQuality = useSwipeStore((s) => s.reloadWithRelaxedQuality);

  const radiusLabel = WALKING_RADIUS_META[context.radiusStep].label;

  let title = `${radiusLabel} 반경 내 영업 중인 후보가 없습니다`;
  if (remaining > 0) {
    title =
      passedCount > 0
        ? '지금까지 찾은 식당을 모두 확인했습니다'
        : '조회한 구역에 영업 중인 후보가 없습니다';
  } else if (passedCount > 0) {
    title = '현재 조건의 식당 후보를 모두 확인했습니다';
  }

  let description =
    '도보 반경을 넓히거나 카테고리 필터를 전체로 변경해 다른 영업 중 매장을 조회할 수 있습니다.';
  if (collectError !== null) {
    description = collectError;
  } else if (remaining > 0) {
    description = `주변 ${depth + remaining}개 구역 중 ${depth}개를 조회했습니다. 남은 구역을 이어서 조회할 수 있습니다.`;
  }

  return (
    <div className="flex h-full w-full flex-col items-center justify-center rounded-2xl border border-zinc-200 bg-white p-6 text-center">
      <p className="text-xs font-semibold uppercase tracking-widest text-zinc-400">
        END OF DECK
      </p>
      <h2 className="mt-2 text-base font-bold text-zinc-900">{title}</h2>
      <p className="mt-1.5 max-w-xs text-xs leading-relaxed text-zinc-500">{description}</p>

      <div className="mt-6 flex w-full max-w-xs flex-col gap-2">
        {remaining > 0 && (
          <button type="button" onClick={() => void collectMore()} className={PRIMARY_BUTTON}>
            {collectError !== null ? (
              <>
                <RefreshCw className="h-3.5 w-3.5" />
                다시 시도
              </>
            ) : (
              <>
                <Plus className="h-3.5 w-3.5" />
                주변 식당 더 찾기
              </>
            )}
          </button>
        )}

        {context.radiusStep !== 'walk15' && (
          <button
            type="button"
            onClick={() => void setRadiusStep('walk15')}
            className={remaining > 0 ? SECONDARY_BUTTON : PRIMARY_BUTTON}
          >
            <Compass className="h-3.5 w-3.5" />
            도보 15분 반경으로 확장
          </button>
        )}

        {context.mood !== 'all' && (
          <button type="button" onClick={() => void setMood('all')} className={SECONDARY_BUTTON}>
            전체 카테고리로 보기
          </button>
        )}

        {passedCount > 0 && (
          <div className="flex gap-2">
            <button
              type="button"
              onClick={undoLastPass}
              className="flex flex-1 items-center justify-center gap-1.5 rounded-xl border border-zinc-200 bg-zinc-50 px-3 py-2.5 text-xs font-semibold text-zinc-700 hover:bg-zinc-100"
            >
              <RotateCcw className="h-3.5 w-3.5" />
              직전 카드 복원
            </button>
            <button
              type="button"
              onClick={replayPassedCards}
              className="flex flex-1 items-center justify-center rounded-xl border border-zinc-200 bg-zinc-50 px-3 py-2.5 text-xs font-semibold tabular-nums text-zinc-700 hover:bg-zinc-100"
            >
              넘긴 {passedCount}곳 다시 보기
            </button>
          </div>
        )}

        {!relaxQuality && (
          <button
            type="button"
            onClick={() => void reloadWithRelaxedQuality()}
            className="w-full rounded-xl border border-zinc-200 px-4 py-2.5 text-xs font-medium text-zinc-500 hover:bg-zinc-50 hover:text-zinc-800"
          >
            평점이 낮거나 평가가 적은 곳까지 보기
          </button>
        )}
      </div>
    </div>
  );
}
