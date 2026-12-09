import { RestaurantCard } from '@/entities/restaurant/ui/RestaurantCard';
import { useSwipeStore } from '@/features/swipe-deck/model/useSwipeStore';
import { Check, RotateCcw, X } from 'lucide-react';
import {
  animate,
  motion,
  useMotionValue,
  useTransform,
  type PanInfo,
} from 'motion/react';
import { useCallback, useRef } from 'react';

const SWIPE_OFFSET_THRESHOLD = 105;
const SWIPE_VELOCITY_THRESHOLD = 500;

export function SwipeDeck() {
  const deck = useSwipeStore((s) => s.deck);
  const passedCount = useSwipeStore((s) => s.passedStack.length);
  const swipeLeft = useSwipeStore((s) => s.swipeLeft);
  const swipeRight = useSwipeStore((s) => s.swipeRight);
  const undoLastPass = useSwipeStore((s) => s.undoLastPass);

  const isAnimatingRef = useRef(false);
  const x = useMotionValue(0);
  const rotate = useTransform(x, [-220, 0, 220], [-10, 0, 10]);
  const selectOpacity = useTransform(x, [25, 105], [0, 1]);
  const passOpacity = useTransform(x, [-105, -25], [1, 0]);
  const nextCardScale = useTransform(x, [-180, 0, 180], [1, 0.96, 1]);

  const topCard = deck[0];
  const nextCard = deck[1];

  const triggerSwipe = useCallback(
    async (direction: 'left' | 'right') => {
      if (!topCard || isAnimatingRef.current) {
        return;
      }
      isAnimatingRef.current = true;
      const targetX = direction === 'right' ? 420 : -420;
      await animate(x, targetX, {
        type: 'tween',
        duration: 0.18,
        ease: 'easeOut',
      });
      if (direction === 'right') {
        x.set(0);
        isAnimatingRef.current = false;
        swipeRight();
      } else {
        swipeLeft();
        x.set(0);
        isAnimatingRef.current = false;
      }
    },
    [swipeLeft, swipeRight, topCard, x]
  );

  const handleDragEnd = (_: MouseEvent | TouchEvent | PointerEvent, info: PanInfo) => {
    const offsetX = info.offset.x;
    const velocityX = info.velocity.x;

    if (offsetX > SWIPE_OFFSET_THRESHOLD || velocityX > SWIPE_VELOCITY_THRESHOLD) {
      void triggerSwipe('right');
      return;
    }
    if (offsetX < -SWIPE_OFFSET_THRESHOLD || velocityX < -SWIPE_VELOCITY_THRESHOLD) {
      void triggerSwipe('left');
      return;
    }
    animate(x, 0, { type: 'spring', stiffness: 440, damping: 30 });
  };

  if (!topCard) {
    return null;
  }

  return (
    <div className="flex h-full w-full flex-col justify-between gap-3">
      {/* Card Stack */}
      <div className="relative min-h-0 flex-1">
        {nextCard && (
          <motion.div
            key={nextCard.id}
            style={{ scale: nextCardScale }}
            className="pointer-events-none absolute inset-0 opacity-70"
          >
            <RestaurantCard candidate={nextCard} isTopCard={false} />
          </motion.div>
        )}

        <motion.div
          key={topCard.id}
          style={{ x, rotate, touchAction: 'pan-y' }}
          drag="x"
          dragElastic={0.85}
          onDragEnd={handleDragEnd}
          whileTap={{ cursor: 'grabbing' }}
          className="absolute inset-0 cursor-grab"
        >
          {/* Editorial Typographic Drag Stamps */}
          <motion.div
            style={{ opacity: selectOpacity }}
            className="pointer-events-none absolute left-5 top-16 z-30 -rotate-6 rounded border-2 border-zinc-900 bg-white/95 px-3.5 py-1 text-sm font-extrabold tracking-widest text-zinc-900 shadow-sm"
          >
            SELECT
          </motion.div>

          <motion.div
            style={{ opacity: passOpacity }}
            className="pointer-events-none absolute right-5 top-16 z-30 rotate-6 rounded border-2 border-red-700 bg-white/95 px-3.5 py-1 text-sm font-extrabold tracking-widest text-red-700 shadow-sm"
          >
            PASS
          </motion.div>

          <RestaurantCard candidate={topCard} isTopCard={true} />
        </motion.div>
      </div>

      {/* Thumb-Zone Controls */}
      <div className="grid shrink-0 grid-cols-3 items-center gap-2.5 pt-1">
        <button
          type="button"
          onClick={() => void triggerSwipe('left')}
          aria-label="패스 (다음 식당 보기)"
          className="flex h-12 items-center justify-center gap-1.5 rounded-xl border border-zinc-300 bg-white text-xs font-semibold text-zinc-700 transition active:scale-[0.98] hover:bg-zinc-50"
        >
          <X className="h-4 w-4" />
          패스
        </button>

        <button
          type="button"
          onClick={undoLastPass}
          disabled={passedCount === 0}
          aria-label="직전 패스한 식당 되돌리기"
          className="flex h-12 items-center justify-center gap-1.5 rounded-xl border border-zinc-200 bg-zinc-100 text-xs font-semibold text-zinc-700 transition active:scale-[0.98] disabled:pointer-events-none disabled:opacity-40 hover:bg-zinc-200/70"
        >
          <RotateCcw className="h-3.5 w-3.5" />
          되돌리기
        </button>

        <button
          type="button"
          onClick={() => void triggerSwipe('right')}
          aria-label="이 식당 선택"
          className="flex h-12 items-center justify-center gap-1.5 rounded-xl bg-zinc-900 text-xs font-semibold text-white transition active:scale-[0.98] hover:bg-zinc-800"
        >
          <Check className="h-4 w-4" />
          선택
        </button>
      </div>
    </div>
  );
}
