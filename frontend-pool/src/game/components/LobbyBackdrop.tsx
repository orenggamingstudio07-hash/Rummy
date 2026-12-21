import React, { useId } from 'react';

/**
 * Pure hardcoded SVG luxury penthouse casino lounge backdrop (replaces `lobby-bg.webp`).
 * Renders at 0 KB network cost and scales sharply from mobile to 4K with soft depth-of-field bokeh.
 */
export const LobbyBackdrop: React.FC = React.memo(() => {
  const uid = useId().replace(/[^a-zA-Z0-9_-]/g, '');
  const id = (name: string) => `lbg-${uid}-${name}`;

  return (
    <div className="lobby-backdrop" aria-hidden="true">
      <svg
        className="lobby-backdrop-svg"
        viewBox="0 0 1600 900"
        preserveAspectRatio="xMidYMid slice"
        xmlns="http://www.w3.org/2000/svg"
        focusable="false"
      >
        <defs>
          {/* Room base ambient gradient */}
          <linearGradient id={id('roomBg')} x1="0%" y1="0%" x2="100%" y2="100%">
            <stop offset="0%" stopColor="#160a06" />
            <stop offset="46%" stopColor="#0f0806" />
            <stop offset="76%" stopColor="#08111c" />
            <stop offset="100%" stopColor="#07050a" />
          </linearGradient>

          {/* Night city skyline window backdrop (right side) */}
          <linearGradient id={id('nightSky')} x1="0%" y1="0%" x2="0%" y2="100%">
            <stop offset="0%" stopColor="#091326" />
            <stop offset="58%" stopColor="#162134" />
            <stop offset="86%" stopColor="#2c2420" />
            <stop offset="100%" stopColor="#120c09" />
          </linearGradient>

          {/* Warm amber wall/chandelier wash (left-center) */}
          <radialGradient id={id('warmLeft')} cx="22%" cy="28%" r="44%">
            <stop offset="0%" stopColor="#f5b84c" stopOpacity="0.34" />
            <stop offset="42%" stopColor="#9c5e18" stopOpacity="0.16" />
            <stop offset="100%" stopColor="#000000" stopOpacity="0" />
          </radialGradient>

          {/* Overhead chandelier spotlight onto table */}
          <radialGradient id={id('topLight')} cx="50%" cy="18%" r="54%">
            <stop offset="0%" stopColor="#ffd77a" stopOpacity="0.22" />
            <stop offset="38%" stopColor="#a6681c" stopOpacity="0.09" />
            <stop offset="100%" stopColor="#000000" stopOpacity="0" />
          </radialGradient>

          {/* Cool city glow bounce (right side) */}
          <radialGradient id={id('cityGlow')} cx="82%" cy="32%" r="36%">
            <stop offset="0%" stopColor="#7ca6e8" stopOpacity="0.22" />
            <stop offset="55%" stopColor="#304870" stopOpacity="0.08" />
            <stop offset="100%" stopColor="#000000" stopOpacity="0" />
          </radialGradient>

          {/* Foreground perspective poker table felt */}
          <radialGradient id={id('felt')} cx="50%" cy="46%" r="56%">
            <stop offset="0%" stopColor="#0f5e42" />
            <stop offset="58%" stopColor="#083827" />
            <stop offset="100%" stopColor="#031710" />
          </radialGradient>

          {/* Mahogany table outer apron */}
          <linearGradient id={id('woodApron')} x1="0%" y1="0%" x2="0%" y2="100%">
            <stop offset="0%" stopColor="#693414" />
            <stop offset="28%" stopColor="#3f1b08" />
            <stop offset="68%" stopColor="#260f04" />
            <stop offset="100%" stopColor="#120602" />
          </linearGradient>

          {/* Brushed brass table rim */}
          <linearGradient id={id('brassRim')} x1="0%" y1="0%" x2="100%" y2="0%">
            <stop offset="0%" stopColor="#5a3609" />
            <stop offset="20%" stopColor="#e5b04d" />
            <stop offset="50%" stopColor="#fff0b3" />
            <stop offset="80%" stopColor="#e5b04d" />
            <stop offset="100%" stopColor="#5a3609" />
          </linearGradient>

          {/* Leather chair gradient */}
          <linearGradient id={id('chair')} x1="0%" y1="0%" x2="0%" y2="100%">
            <stop offset="0%" stopColor="#2c2422" />
            <stop offset="32%" stopColor="#171212" />
            <stop offset="100%" stopColor="#090606" />
          </linearGradient>

          {/* Gold spade wall crest */}
          <linearGradient id={id('spadeCrest')} x1="0%" y1="0%" x2="0%" y2="100%">
            <stop offset="0%" stopColor="#e8ba58" stopOpacity="0.48" />
            <stop offset="55%" stopColor="#94621c" stopOpacity="0.28" />
            <stop offset="100%" stopColor="#3f2708" stopOpacity="0.16" />
          </linearGradient>

          {/* Bokeh gold glow */}
          <radialGradient id={id('bokehGold')} cx="50%" cy="50%" r="50%">
            <stop offset="0%" stopColor="#ffe79e" stopOpacity="0.9" />
            <stop offset="45%" stopColor="#f5a623" stopOpacity="0.45" />
            <stop offset="100%" stopColor="#f5a623" stopOpacity="0" />
          </radialGradient>

          {/* Soft depth-of-field blur filters */}
          <filter id={id('blurSoft')} x="-20%" y="-20%" width="140%" height="140%">
            <feGaussianBlur stdDeviation="8" />
          </filter>
          <filter id={id('blurDeep')} x="-20%" y="-20%" width="140%" height="140%">
            <feGaussianBlur stdDeviation="16" />
          </filter>
          <filter id={id('blurBokeh')} x="-30%" y="-30%" width="160%" height="160%">
            <feGaussianBlur stdDeviation="5" />
          </filter>

          <clipPath id={id('windowClip')}>
            <rect x="920" y="0" width="680" height="465" />
          </clipPath>
        </defs>

        {/* 1. Base lounge room tone */}
        <rect width="1600" height="900" fill={`url(#${id('roomBg')})`} />

        {/* 2. Tall floor-to-ceiling night skyline window (right half) */}
        <g clipPath={`url(#${id('windowClip')})`}>
          <rect x="920" y="0" width="680" height="465" fill={`url(#${id('nightSky')})`} />
          {/* Distant blurred skyscrapers */}
          <g filter={`url(#${id('blurSoft')})`} opacity="0.72">
            <rect x="960" y="120" width="54" height="310" fill="#0d1422" />
            <rect x="1028" y="80" width="68" height="350" fill="#101829" />
            <rect x="1110" y="140" width="58" height="290" fill="#0b111d" />
            <rect x="1182" y="65" width="76" height="365" fill="#121c30" />
            <rect x="1272" y="130" width="62" height="300" fill="#0d1524" />
            <rect x="1348" y="95" width="84" height="335" fill="#111a2b" />
            <rect x="1445" y="148" width="66" height="282" fill="#0b111d" />
          </g>
          {/* Warm city window bokeh lights */}
          <g filter={`url(#${id('blurBokeh')})`}>
            <circle cx="990" cy="185" r="9" fill="#ffd98a" opacity="0.65" />
            <circle cx="1055" cy="145" r="11" fill="#ffcf70" opacity="0.58" />
            <circle cx="1072" cy="215" r="8" fill="#8bb9ff" opacity="0.52" />
            <circle cx="1142" cy="200" r="10" fill="#ffe19e" opacity="0.6" />
            <circle cx="1210" cy="135" r="12" fill="#ffd27a" opacity="0.68" />
            <circle cx="1228" cy="225" r="9" fill="#9bc2ff" opacity="0.5" />
            <circle cx="1302" cy="190" r="10" fill="#ffcf70" opacity="0.62" />
            <circle cx="1378" cy="160" r="13" fill="#ffe6a8" opacity="0.72" />
            <circle cx="1408" cy="240" r="9" fill="#f5a623" opacity="0.55" />
            <circle cx="1475" cy="205" r="10" fill="#ffd98a" opacity="0.6" />
            <circle cx="1030" cy="300" r="18" fill="#f5b84c" opacity="0.32" />
            <circle cx="1245" cy="310" r="22" fill="#f5b84c" opacity="0.28" />
            <circle cx="1395" cy="305" r="20" fill="#7aa6eb" opacity="0.24" />
            {/* River reflection horizontal streaks */}
            <rect x="960" y="348" width="560" height="4" fill="#ffcf70" opacity="0.26" />
            <rect x="1020" y="366" width="440" height="3" fill="#9bc2ff" opacity="0.22" />
          </g>
          {/* Window mullions */}
          <rect x="1135" y="0" width="14" height="465" fill="#090605" opacity="0.88" />
          <rect x="1360" y="0" width="14" height="465" fill="#090605" opacity="0.88" />
        </g>

        {/* 3. Left luxury paneled lounge wall + giant golden spade emblem */}
        <g filter={`url(#${id('blurSoft')})`} opacity="0.9">
          <rect x="0" y="0" width="930" height="470" fill="#170b07" opacity="0.78" />
          {/* Warm wood vertical slats */}
          <g fill="#2b1609" opacity="0.48">
            <rect x="40" y="0" width="18" height="430" />
            <rect x="74" y="0" width="18" height="430" />
            <rect x="470" y="0" width="18" height="430" />
            <rect x="504" y="0" width="18" height="430" />
            <rect x="538" y="0" width="18" height="430" />
            <rect x="860" y="0" width="24" height="465" />
          </g>
          {/* Wall framed spade crest (matches luxury VIP club room look) */}
          <rect
            x="145"
            y="38"
            width="245"
            height="250"
            rx="10"
            fill="#0d0705"
            stroke="#b8892c"
            strokeOpacity="0.28"
            strokeWidth="4"
          />
          <path
            d="M268 78 C268 78 198 148 198 194 C198 220 219 236 242 236 C255 236 263 228 268 218 C273 228 281 236 294 236 C317 236 338 220 338 194 C338 148 268 78 268 78 Z M254 222 L242 262 L294 262 L282 222 Z"
            fill={`url(#${id('spadeCrest')})`}
          />
          {/* Dark green VIP sofa silhouette + warm cushions */}
          <rect x="60" y="340" width="380" height="86" rx="18" fill="#0d2119" />
          <rect x="115" y="348" width="48" height="44" rx="8" fill="#8f5f24" opacity="0.58" />
          <rect x="330" y="348" width="48" height="44" rx="8" fill="#8f5f24" opacity="0.58" />
          {/* Ambient golden wall sconces */}
          <circle cx="515" cy="128" r="24" fill={`url(#${id('bokehGold')})`} opacity="0.55" />
          <circle cx="96" cy="182" r="22" fill={`url(#${id('bokehGold')})`} opacity="0.48" />
          {/* Subtle floating angled playing card silhouettes */}
          <g transform="translate(745,175) rotate(14)" opacity="0.28">
            <rect x="0" y="0" width="84" height="118" rx="8" fill="#1b1410" stroke="#c89a42" strokeWidth="2.5" />
            <path d="M42 36 L58 60 L42 84 L26 60 Z" fill="#c89a42" opacity="0.65" />
          </g>
          <g transform="translate(825,130) rotate(-10)" opacity="0.2">
            <rect x="0" y="0" width="76" height="108" rx="8" fill="#1b1410" stroke="#c89a42" strokeWidth="2" />
          </g>
        </g>

        {/* 4. Glossy reflective floor strip */}
        <rect x="0" y="438" width="1600" height="160" fill="#0c0806" opacity="0.88" />
        <ellipse cx="380" cy="465" rx="280" ry="38" fill="#c98e2c" opacity="0.1" filter={`url(#${id('blurDeep')})`} />
        <ellipse cx="1180" cy="465" rx="300" ry="36" fill="#6f94d6" opacity="0.1" filter={`url(#${id('blurDeep')})`} />

        {/* 5. Flanking blurred dark leather club chairs */}
        <g filter={`url(#${id('blurSoft')})`}>
          <path
            d="M40 375 C70 340, 210 335, 255 375 C270 430, 260 525, 235 565 L25 565 C10 500, 18 415, 40 375 Z"
            fill={`url(#${id('chair')})`}
            stroke="#3d2f2b"
            strokeOpacity="0.4"
            strokeWidth="3"
          />
          <path
            d="M1560 375 C1530 340, 1390 335, 1345 375 C1330 430, 1340 525, 1365 565 L1575 565 C1590 500, 1582 415, 1560 375 Z"
            fill={`url(#${id('chair')})`}
            stroke="#3d2f2b"
            strokeOpacity="0.4"
            strokeWidth="3"
          />
        </g>

        {/* 6. Perspective-blurred foreground luxury oval Rummy table */}
        <g filter={`url(#${id('blurSoft')})`}>
          {/* Table outer mahogany base */}
          <ellipse cx="800" cy="705" rx="815" ry="268" fill={`url(#${id('woodApron')})`} />
          {/* Gleaming front brass apron band */}
          <path
            d="M 18 672 A 805 248 0 0 0 1582 672"
            fill="none"
            stroke={`url(#${id('brassRim')})`}
            strokeWidth="18"
            opacity="0.72"
          />
          {/* Padded rail rim */}
          <ellipse
            cx="800"
            cy="588"
            rx="785"
            ry="184"
            fill="#2b1207"
            stroke="#4a220c"
            strokeWidth="22"
          />
          {/* Brushed brass inner inlay */}
          <ellipse
            cx="800"
            cy="576"
            rx="728"
            ry="154"
            fill="none"
            stroke={`url(#${id('brassRim')})`}
            strokeWidth="6"
            opacity="0.55"
          />
          {/* Recessed emerald felt */}
          <ellipse cx="800" cy="576" rx="712" ry="145" fill={`url(#${id('felt')})`} />
          {/* Left & right brass cup holders */}
          <ellipse cx="215" cy="618" rx="44" ry="19" fill="#170b04" stroke="#c89234" strokeWidth="6" opacity="0.72" />
          <ellipse cx="1385" cy="618" rx="44" ry="19" fill="#170b04" stroke="#c89234" strokeWidth="6" opacity="0.72" />
          {/* Foreground dark shadow under edge */}
          <ellipse cx="800" cy="860" rx="880" ry="110" fill="#030202" opacity="0.92" />
        </g>

        {/* 7. Soft foreground left stacked gold/black poker chips */}
        <g filter={`url(#${id('blurBokeh')})`} opacity="0.78">
          <ellipse cx="215" cy="825" rx="68" ry="30" fill="#1b140d" stroke="#d4a03a" strokeWidth="6" />
          <ellipse cx="215" cy="810" rx="68" ry="30" fill="#2b1d0f" stroke="#f0c05a" strokeWidth="5" />
          <ellipse cx="215" cy="795" rx="68" ry="30" fill="#18120c" stroke="#d4a03a" strokeWidth="6" />
          <ellipse cx="90" cy="815" rx="52" ry="22" fill="#2c1d0e" stroke="#e5b04d" strokeWidth="4" />
          <ellipse cx="90" cy="802" rx="52" ry="22" fill="#1a120a" stroke="#f5c96e" strokeWidth="4" />
          <ellipse cx="90" cy="790" rx="52" ry="22" fill="#2c1d0e" stroke="#e5b04d" strokeWidth="4" />
        </g>

        {/* 8. Ambient warm lighting washes */}
        <rect width="1600" height="900" fill={`url(#${id('warmLeft')})`} />
        <rect width="1600" height="900" fill={`url(#${id('topLight')})`} />
        <rect width="1600" height="900" fill={`url(#${id('cityGlow')})`} />

        {/* Subtle warm floating bokeh specks */}
        <g filter={`url(#${id('blurBokeh')})`}>
          <circle cx="320" cy="190" r="14" fill="#ffd982" opacity="0.16" />
          <circle cx="620" cy="140" r="18" fill="#f5b84c" opacity="0.12" />
          <circle cx="1010" cy="170" r="12" fill="#ffe6a8" opacity="0.16" />
          <circle cx="440" cy="390" r="20" fill="#f5b84c" opacity="0.1" />
        </g>
      </svg>
    </div>
  );
});

LobbyBackdrop.displayName = 'LobbyBackdrop';
