const preloadedUrls = new Set<string>();

export function preloadCandidateImages(photoUrls: ReadonlyArray<string>): void {
  if (typeof window === 'undefined' || typeof Image === 'undefined') {
    return;
  }
  for (const url of photoUrls) {
    if (!url || preloadedUrls.has(url)) {
      continue;
    }
    preloadedUrls.add(url);
    const img = new Image();
    img.decoding = 'async';
    img.src = url;
  }
}
