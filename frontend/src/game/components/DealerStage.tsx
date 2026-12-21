import React, { useEffect, useState } from 'react';

export interface DealerStageProps {
  /** Static transparent WebP/PNG cutout used immediately and as video poster/fallback. */
  posterSrc?: string;
  /** Optional VP9/WebM video URL (supports alpha transparency on Chrome/Edge/Firefox/Android). */
  webmSrc?: string;
  /** Optional HEVC/MP4 video URL (supports alpha transparency on Safari/iOS or opaque dark bg). */
  mp4Src?: string;
  /** Alt text for accessibility. */
  alt?: string;
}

/**
 * Isolated dealer layer positioned inside the top center cutout notch of the
 * hardcoded SVG table (`left: 39.5189%`, `top: 0`, `width: 20.9622%`, `height: 41.2875%`
 * matching the exact 366×372 crop of the 1746×901 board).
 *
 * Today renders the lightweight transparent `dealer.webp` cutout (~20 KB).
 * Later, simply pass `webmSrc` / `mp4Src` to swap in a looping dealer video
 * (idle breathing, dealing clip, celebration) with automatic poster fallback
 * and `prefers-reduced-motion` respect.
 */
export const DealerStage: React.FC<DealerStageProps> = React.memo(
  ({
    posterSrc = '/dealer.webp',
    webmSrc,
    mp4Src,
    alt = 'Table Dealer',
  }) => {
    const [reduceMotion, setReduceMotion] = useState(false);

    useEffect(() => {
      if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') return;
      const mq = window.matchMedia('(prefers-reduced-motion: reduce)');
      const update = () => setReduceMotion(mq.matches);
      update();
      mq.addEventListener?.('change', update);
      return () => mq.removeEventListener?.('change', update);
    }, []);

    const hasVideo = Boolean((webmSrc || mp4Src) && !reduceMotion);

    return (
      <div className="table-dealer-layer" aria-hidden="true">
        {hasVideo ? (
          <video
            className="table-dealer-media"
            poster={posterSrc}
            autoPlay
            loop
            muted
            playsInline
            preload="auto"
          >
            {webmSrc && <source src={webmSrc} type='video/webm; codecs="vp9"' />}
            {mp4Src && <source src={mp4Src} type="video/mp4" />}
          </video>
        ) : (
          <img
            className="table-dealer-media"
            src={posterSrc}
            alt={alt}
            draggable={false}
            decoding="async"
          />
        )}
      </div>
    );
  },
);

DealerStage.displayName = 'DealerStage';
