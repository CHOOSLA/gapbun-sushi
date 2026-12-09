import type { RestaurantCandidate } from '@/entities/restaurant/model/schema';
import { Clock, Footprints, Star } from 'lucide-react';
import { useEffect, useState, type MouseEvent } from 'react';

interface RestaurantCardProps {
  candidate: RestaurantCandidate;
  isTopCard: boolean;
}

export function RestaurantCard({ candidate, isTopCard }: RestaurantCardProps) {
  const [photoIdx, setPhotoIdx] = useState(0);
  const [failedPhotos, setFailedPhotos] = useState<Record<number, boolean>>({});

  useEffect(() => {
    setPhotoIdx(0);
    setFailedPhotos({});
  }, [candidate.id]);

  const totalPhotos = candidate.photos.length;
  const activePhotoUrl = candidate.photos[photoIdx] ?? candidate.photos[0];
  const isImageFailed = Boolean(failedPhotos[photoIdx]);

  const handlePhotoStep = (e: MouseEvent<HTMLDivElement>) => {
    if (totalPhotos <= 1) {
      return;
    }
    const rect = e.currentTarget.getBoundingClientRect();
    const clickX = e.clientX - rect.left;
    if (clickX > rect.width * 0.5) {
      setPhotoIdx((prev) => (prev + 1) % totalPhotos);
    } else {
      setPhotoIdx((prev) => (prev - 1 + totalPhotos) % totalPhotos);
    }
  };

  return (
    <article
      onClick={handlePhotoStep}
      className="flex h-full w-full select-none flex-col overflow-hidden rounded-2xl border border-zinc-200 bg-white shadow-[0_10px_32px_rgb(24,24,27,0.07)]"
      aria-label={`${candidate.name}, ${candidate.categoryLabel}, 도보 ${candidate.walkingMinutes}분`}
    >
      {/* Photo Area */}
      <div className="relative min-h-0 flex-1 bg-zinc-100">
        {!isImageFailed ? (
          <img
            src={activePhotoUrl}
            alt={`${candidate.name} 대표 음식 사진`}
            fetchPriority={isTopCard && photoIdx === 0 ? 'high' : 'low'}
            decoding="async"
            draggable={false}
            onError={() => setFailedPhotos((prev) => ({ ...prev, [photoIdx]: true }))}
            className="h-full w-full object-cover"
          />
        ) : (
          <div className="flex h-full w-full flex-col items-center justify-center bg-zinc-100 p-6 text-center">
            <span className="text-xs font-semibold uppercase tracking-widest text-zinc-400">
              PHOTO UNAVAILABLE
            </span>
            <p className="mt-1.5 text-sm font-semibold text-zinc-600">
              {candidate.categoryLabel}
            </p>
          </div>
        )}

        {totalPhotos > 1 && (
          <div className="pointer-events-none absolute inset-x-3.5 top-3 z-20 flex gap-1.5">
            {candidate.photos.map((photo, idx) => (
              <span
                key={photo}
                className={`h-0.5 flex-1 rounded-full transition-colors ${
                  idx === photoIdx ? 'bg-white' : 'bg-white/40'
                }`}
              />
            ))}
          </div>
        )}

        {/* Distance & Closing Status Badges */}
        <div className="pointer-events-none absolute inset-x-3.5 top-6 z-20 flex items-center justify-between gap-2">
          <span className="inline-flex items-center gap-1.5 rounded-full bg-zinc-900/85 px-3 py-1 text-xs font-semibold tabular-nums text-white backdrop-blur-xs">
            <Footprints className="h-3.5 w-3.5" />
            도보 {candidate.walkingMinutes}분 ({candidate.distanceMeters}m)
          </span>

          {candidate.isClosingSoon && (
            <span className="inline-flex items-center gap-1 rounded-full border border-amber-300 bg-amber-100 px-2.5 py-1 text-xs font-bold tabular-nums text-amber-950">
              <Clock className="h-3.5 w-3.5" />
              마감 임박 {candidate.closesAtLabel ?? ''}
            </span>
          )}
        </div>
      </div>

      {/* Editorial Information Panel */}
      <div className="flex shrink-0 flex-col gap-2.5 border-t border-zinc-100 bg-white px-5 py-4">
        <div className="flex items-center justify-between gap-2 text-xs">
          <span className="font-semibold text-zinc-700">{candidate.categoryLabel}</span>
          <span className="tabular-nums text-zinc-500">
            {candidate.closesAtLabel ? `영업 중 / ${candidate.closesAtLabel}` : '영업 중'}
          </span>
        </div>

        <div>
          <h2 className="line-clamp-1 text-xl font-bold tracking-tight text-zinc-900">
            {candidate.name}
          </h2>
          {candidate.localName !== candidate.name && (
            <p className="mt-0.5 truncate text-xs text-zinc-500">
              {candidate.localName}
            </p>
          )}
        </div>

        <div className="flex flex-wrap items-center justify-between gap-2 border-t border-zinc-100 pt-2.5 text-xs tabular-nums text-zinc-600">
          <div className="flex items-center gap-2.5">
            <span className="inline-flex items-center gap-1 font-semibold text-zinc-900">
              <Star className="h-3.5 w-3.5 fill-zinc-900 text-zinc-900" />
              {candidate.rating.toFixed(1)}
              <span className="font-normal text-zinc-400">
                ({candidate.userRatingCount.toLocaleString()})
              </span>
            </span>

            {candidate.priceLabel && (
              <span className="rounded bg-zinc-100 px-2 py-0.5 font-medium text-zinc-700">
                {candidate.priceLabel}
              </span>
            )}
          </div>

          <span className="max-w-[150px] truncate text-zinc-400">
            {candidate.shortAddress}
          </span>
        </div>
      </div>
    </article>
  );
}
