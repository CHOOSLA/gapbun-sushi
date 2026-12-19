import {
  FOOD_MOOD_CHIPS,
  WALKING_RADIUS_META,
  type WalkingRadiusStep,
} from '@/entities/restaurant/model/schema';
import { useSwipeStore } from '@/features/swipe-deck/model/useSwipeStore';
import { useEffect, useRef } from 'react';

const RADIUS_STEPS: ReadonlyArray<WalkingRadiusStep> = ['walk5', 'walk10', 'walk15'];

export function MoodRadiusBar() {
  const activeMood = useSwipeStore((s) => s.context.mood);
  const activeRadius = useSwipeStore((s) => s.context.radiusStep);
  const setMood = useSwipeStore((s) => s.setMood);
  const setRadiusStep = useSwipeStore((s) => s.setRadiusStep);
  const activeChipRef = useRef<HTMLButtonElement | null>(null);

  // 덱 소진 화면에서 카테고리를 바꾸면 고른 칩이 화면 밖에 있을 수 있다
  useEffect(() => {
    activeChipRef.current?.scrollIntoView({ block: 'nearest', inline: 'nearest' });
  }, [activeMood]);

  return (
    <div className="flex shrink-0 flex-col gap-2">
      {/* Text-Only Category Tabs */}
      <div
        role="tablist"
        aria-label="음식 카테고리"
        // 스크롤바가 없어 마우스로는 오른쪽 칩에 닿을 수 없으므로 휠로 넘길 수 있게 한다
        onWheel={(e) => {
          e.currentTarget.scrollLeft += e.deltaY;
        }}
        className="no-scrollbar -mx-4 flex scroll-px-4 gap-1.5 overflow-x-auto px-4"
      >
        {FOOD_MOOD_CHIPS.map((chip) => {
          const selected = activeMood === chip.id;
          return (
            <button
              key={chip.id}
              ref={selected ? activeChipRef : undefined}
              type="button"
              role="tab"
              aria-selected={selected}
              onClick={() => void setMood(chip.id)}
              className={`shrink-0 rounded-full border px-3 py-1.5 text-xs font-semibold transition active:scale-95 ${
                selected
                  ? 'border-zinc-900 bg-zinc-900 text-white'
                  : 'border-zinc-200 bg-white text-zinc-600 hover:border-zinc-300 hover:text-zinc-900'
              }`}
            >
              {chip.label}
            </button>
          );
        })}
      </div>

      {/* Walking Radius Switcher */}
      <div className="flex items-center justify-between text-xs">
        <span className="text-[11px] text-zinc-500">
          현재 영업 중인 매장만 표시
        </span>
        <div
          role="group"
          aria-label="도보 거리 반경"
          className="inline-flex rounded-lg border border-zinc-200 bg-zinc-100 p-0.5"
        >
          {RADIUS_STEPS.map((step) => {
            const active = activeRadius === step;
            return (
              <button
                key={step}
                type="button"
                onClick={() => void setRadiusStep(step)}
                className={`rounded-md px-2.5 py-1 text-[11px] font-semibold tabular-nums transition ${
                  active
                    ? 'bg-white text-zinc-900 shadow-2xs'
                    : 'text-zinc-500 hover:text-zinc-800'
                }`}
              >
                도보 {WALKING_RADIUS_META[step].shortLabel}
              </button>
            );
          })}
        </div>
      </div>
    </div>
  );
}
