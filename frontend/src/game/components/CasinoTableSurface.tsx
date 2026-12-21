import React, { useId } from 'react';
import type { TableBoardTheme } from '../utils/preloadTableShell';

interface CasinoTableSurfaceProps {
  theme?: TableBoardTheme;
}

interface FeltPalette {
  center: string;
  mid: string;
  edge: string;
  deep: string;
  patternStroke: string;
  patternFill: string;
  carpetBase: string;
  carpetMid: string;
  carpetDark: string;
  carpetStroke: string;
  lampGlow: string;
}

const THEME_PALETTES: Record<TableBoardTheme, FeltPalette> = {
  royal: {
    center: '#1d8751',
    mid: '#12693d',
    edge: '#0a4326',
    deep: '#052213',
    patternStroke: '#2ea86a',
    patternFill: '#0b4729',
    carpetBase: '#14301e',
    carpetMid: '#0c2114',
    carpetDark: '#040b06',
    carpetStroke: '#2d5e3b',
    lampGlow: '#f6bc52',
  },
  points: {
    center: '#1d8751',
    mid: '#12693d',
    edge: '#0a4326',
    deep: '#052213',
    patternStroke: '#2ea86a',
    patternFill: '#0b4729',
    carpetBase: '#14301e',
    carpetMid: '#0c2114',
    carpetDark: '#040b06',
    carpetStroke: '#2d5e3b',
    lampGlow: '#f6bc52',
  },
  pool: {
    center: '#126b6e',
    mid: '#0c4f52',
    edge: '#073538',
    deep: '#031e20',
    patternStroke: '#1e8a8d',
    patternFill: '#083c3e',
    carpetBase: '#0d2629',
    carpetMid: '#081a1c',
    carpetDark: '#030a0b',
    carpetStroke: '#1f4f52',
    lampGlow: '#f5b84c',
  },
  deals: {
    center: '#1b5f80',
    mid: '#124660',
    edge: '#0a2d40',
    deep: '#041824',
    patternStroke: '#297ca3',
    patternFill: '#0d364d',
    carpetBase: '#0e202c',
    carpetMid: '#08151d',
    carpetDark: '#03080b',
    carpetStroke: '#20455a',
    lampGlow: '#f5b84c',
  },
  '21card': {
    center: '#6d1f36',
    mid: '#4f1526',
    edge: '#340c18',
    deep: '#1c050c',
    patternStroke: '#8f2c48',
    patternFill: '#3e101d',
    carpetBase: '#241016',
    carpetMid: '#18090d',
    carpetDark: '#090304',
    carpetStroke: '#4c222d',
    lampGlow: '#f5b84c',
  },
};

/**
 * Exact perspective-matched oval rummy table paths in 1746×901 viewBox space,
 * aligned with `table-board.webp` so seat coordinates and `HANDS_X`/`HANDS_Y`
 * stay pixel-accurate without loading a full-board bitmap.
 */
const OUTER_WOOD_PATH = [
  'M 344 196',
  'L 638 196',
  'C 644 196, 650 201, 651 208',
  'L 652 222',
  'C 686 254, 766 268, 873 268',
  'C 980 268, 1060 254, 1094 222',
  'L 1095 208',
  'C 1096 201, 1102 196, 1108 196',
  'L 1402 196',
  'C 1554 196, 1672 346, 1674 606',
  'C 1675 748, 1558 842, 1396 842',
  'L 350 842',
  'C 188 842, 71 748, 72 606',
  'C 74 346, 192 196, 344 196',
  'Z',
].join(' ');

const MID_BEVEL_PATH = [
  'M 346 232',
  'L 636 232',
  'C 641 232, 645 235, 646 240',
  'C 674 264, 756 276, 873 276',
  'C 990 276, 1072 264, 1100 240',
  'C 1101 235, 1105 232, 1110 232',
  'L 1400 232',
  'C 1522 232, 1624 364, 1626 604',
  'C 1627 720, 1534 794, 1396 794',
  'L 350 794',
  'C 212 794, 119 720, 120 604',
  'C 122 364, 224 232, 346 232',
  'Z',
].join(' ');

const GOLD_LIP_PATH = [
  'M 348 250',
  'L 632 250',
  'C 640 250, 646 253, 650 258',
  'C 686 280, 766 290, 873 290',
  'C 980 290, 1060 280, 1096 258',
  'C 1100 253, 1106 250, 1114 250',
  'L 1398 250',
  'C 1510 250, 1598 378, 1600 602',
  'C 1601 704, 1518 768, 1396 768',
  'L 350 768',
  'C 228 768, 145 704, 146 602',
  'C 148 378, 236 250, 348 250',
  'Z',
].join(' ');

const FELT_PATH = [
  'M 350 259',
  'L 630 259',
  'C 638 259, 644 262, 649 267',
  'C 686 288, 768 298, 873 298',
  'C 978 298, 1060 288, 1097 267',
  'C 1102 262, 1108 259, 1116 259',
  'L 1396 259',
  'C 1502 259, 1588 384, 1590 600',
  'C 1591 696, 1510 758, 1394 758',
  'L 352 758',
  'C 236 758, 155 696, 156 600',
  'C 158 384, 244 259, 350 259',
  'Z',
].join(' ');

const TOP_NOTCH_GOLD_HIGHLIGHT =
  'M 642 252 C 680 276, 764 287, 873 287 C 982 287, 1066 276, 1104 252';

/**
 * Pure hardcoded SVG casino table (mahogany rail, brushed brass trim,
 * burgundy padded leather armrests, emerald jacquard felt, carpet & lamps).
 * Zero external image requests — renders razor-sharp at any resolution.
 */
export const CasinoTableSurface: React.FC<CasinoTableSurfaceProps> = React.memo(
  ({ theme = 'royal' }) => {
    const uid = useId().replace(/[^a-zA-Z0-9_-]/g, '');
    const p = THEME_PALETTES[theme] ?? THEME_PALETTES.royal;

    const id = (name: string) => `cts-${uid}-${name}`;

    return (
      <div className="casino-table-surface" aria-hidden="true">
        <svg
          className="casino-table-surface-svg"
          viewBox="0 0 1746 901"
          preserveAspectRatio="none"
          xmlns="http://www.w3.org/2000/svg"
          focusable="false"
          style={{ overflow: 'visible' }}
        >
          <defs>
            {/* Carpet background radial & jacquard diamond pattern */}
            <radialGradient id={id('carpetBg')} cx="50%" cy="46%" r="68%" fx="50%" fy="42%">
              <stop offset="0%" stopColor={p.carpetBase} />
              <stop offset="56%" stopColor={p.carpetMid} />
              <stop offset="100%" stopColor={p.carpetDark} />
            </radialGradient>

            <pattern
              id={id('carpetPat')}
              width="66"
              height="66"
              patternUnits="userSpaceOnUse"
              patternTransform="rotate(24)"
            >
              <path
                d="M33 2 L64 33 L33 64 L2 33 Z"
                fill="none"
                stroke={p.carpetStroke}
                strokeOpacity="0.45"
                strokeWidth="1.6"
              />
              <path
                d="M33 14 L52 33 L33 52 L14 33 Z"
                fill={p.carpetStroke}
                fillOpacity="0.16"
                stroke="#b88e32"
                strokeOpacity="0.14"
                strokeWidth="1"
              />
              <circle cx="33" cy="33" r="2.2" fill="#d4af37" fillOpacity="0.18" />
              <path
                d="M33 22 L37 33 L33 44 L29 33 Z M22 33 L33 29 L44 33 L33 37 Z"
                fill="#d4af37"
                fillOpacity="0.1"
              />
              <circle cx="0" cy="0" r="2.4" fill={p.carpetStroke} fillOpacity="0.34" />
              <circle cx="66" cy="0" r="2.4" fill={p.carpetStroke} fillOpacity="0.34" />
              <circle cx="0" cy="66" r="2.4" fill={p.carpetStroke} fillOpacity="0.34" />
              <circle cx="66" cy="66" r="2.4" fill={p.carpetStroke} fillOpacity="0.34" />
            </pattern>

            {/* Warm top-corner casino lamp pools */}
            <radialGradient id={id('lampLeft')} cx="0%" cy="0%" r="100%">
              <stop offset="0%" stopColor="#ffe49e" stopOpacity="0.58" />
              <stop offset="28%" stopColor={p.lampGlow} stopOpacity="0.24" />
              <stop offset="68%" stopColor="#8c5412" stopOpacity="0.06" />
              <stop offset="100%" stopColor="#000000" stopOpacity="0" />
            </radialGradient>

            <radialGradient id={id('lampRight')} cx="100%" cy="0%" r="100%">
              <stop offset="0%" stopColor="#ffe49e" stopOpacity="0.58" />
              <stop offset="28%" stopColor={p.lampGlow} stopOpacity="0.24" />
              <stop offset="68%" stopColor="#8c5412" stopOpacity="0.06" />
              <stop offset="100%" stopColor="#000000" stopOpacity="0" />
            </radialGradient>

            {/* Bottom warm corner bounce */}
            <radialGradient id={id('botGlowL')} cx="12%" cy="100%" r="36%">
              <stop offset="0%" stopColor="#d99a32" stopOpacity="0.16" />
              <stop offset="100%" stopColor="#000000" stopOpacity="0" />
            </radialGradient>
            <radialGradient id={id('botGlowR')} cx="88%" cy="100%" r="36%">
              <stop offset="0%" stopColor="#d99a32" stopOpacity="0.16" />
              <stop offset="100%" stopColor="#000000" stopOpacity="0" />
            </radialGradient>

            {/* Lamp sconce glass glow */}
            <radialGradient id={id('sconceGlass')} cx="50%" cy="46%" r="54%">
              <stop offset="0%" stopColor="#fff7d1" />
              <stop offset="45%" stopColor="#ffbc42" />
              <stop offset="85%" stopColor="#b9560a" />
              <stop offset="100%" stopColor="#4c1c03" />
            </radialGradient>

            {/* Mahogany outer wood rail gradient */}
            <linearGradient id={id('woodOuter')} x1="0%" y1="0%" x2="0%" y2="100%">
              <stop offset="0%" stopColor="#7a3210" />
              <stop offset="18%" stopColor="#5e2007" />
              <stop offset="46%" stopColor="#8a380d" />
              <stop offset="76%" stopColor="#4d1805" />
              <stop offset="100%" stopColor="#260a02" />
            </linearGradient>

            <linearGradient id={id('woodHighlight')} x1="0%" y1="0%" x2="100%" y2="0%">
              <stop offset="0%" stopColor="#2f0e03" />
              <stop offset="12%" stopColor="#9c4212" />
              <stop offset="30%" stopColor="#6c2508" />
              <stop offset="50%" stopColor="#a84915" />
              <stop offset="70%" stopColor="#6c2508" />
              <stop offset="88%" stopColor="#9c4212" />
              <stop offset="100%" stopColor="#2f0e03" />
            </linearGradient>

            {/* Wood grain lines pattern */}
            <pattern
              id={id('woodGrain')}
              width="240"
              height="60"
              patternUnits="userSpaceOnUse"
            >
              <path
                d="M0 10 C60 4, 180 18, 240 10 M0 24 C80 30, 160 18, 240 24 M0 40 C70 34, 170 48, 240 40 M0 54 C90 60, 150 48, 240 54"
                fill="none"
                stroke="#1f0701"
                strokeOpacity="0.28"
                strokeWidth="2.4"
              />
              <path
                d="M0 16 C80 10, 160 22, 240 16 M0 32 C60 38, 180 26, 240 32 M0 48 C80 42, 160 54, 240 48"
                fill="none"
                stroke="#cf732f"
                strokeOpacity="0.14"
                strokeWidth="1.2"
              />
            </pattern>

            {/* Metallic brushed brass / gold trim */}
            <linearGradient id={id('brassGrad')} x1="0%" y1="0%" x2="0%" y2="100%">
              <stop offset="0%" stopColor="#fff1b8" />
              <stop offset="16%" stopColor="#e5ad48" />
              <stop offset="48%" stopColor="#9a6415" />
              <stop offset="76%" stopColor="#e6b04d" />
              <stop offset="100%" stopColor="#543307" />
            </linearGradient>

            <linearGradient id={id('brassRim')} x1="0%" y1="0%" x2="100%" y2="0%">
              <stop offset="0%" stopColor="#a6711f" />
              <stop offset="18%" stopColor="#ffe7a3" />
              <stop offset="36%" stopColor="#c4872a" />
              <stop offset="50%" stopColor="#fff2c2" />
              <stop offset="64%" stopColor="#c4872a" />
              <stop offset="82%" stopColor="#ffe7a3" />
              <stop offset="100%" stopColor="#a6711f" />
            </linearGradient>

            {/* Burgundy leather armrest cushions */}
            <linearGradient id={id('leatherTop')} x1="0%" y1="0%" x2="0%" y2="100%">
              <stop offset="0%" stopColor="#8f3636" />
              <stop offset="22%" stopColor="#692020" />
              <stop offset="62%" stopColor="#461212" />
              <stop offset="100%" stopColor="#260707" />
            </linearGradient>

            <linearGradient id={id('leatherBot')} x1="0%" y1="0%" x2="0%" y2="100%">
              <stop offset="0%" stopColor="#7a2c2b" />
              <stop offset="18%" stopColor="#571b1b" />
              <stop offset="68%" stopColor="#390f0f" />
              <stop offset="100%" stopColor="#1e0606" />
            </linearGradient>

            {/* Felt emerald surface gradient */}
            <radialGradient id={id('feltGrad')} cx="50%" cy="54%" r="58%" fx="50%" fy="50%">
              <stop offset="0%" stopColor={p.center} />
              <stop offset="52%" stopColor={p.mid} />
              <stop offset="84%" stopColor={p.edge} />
              <stop offset="100%" stopColor={p.deep} />
            </radialGradient>

            {/* Casino felt diamond-clover jacquard weave */}
            <pattern
              id={id('feltPat')}
              width="58"
              height="58"
              patternUnits="userSpaceOnUse"
              patternTransform="rotate(45)"
            >
              <rect
                x="4"
                y="4"
                width="50"
                height="50"
                fill="none"
                stroke={p.patternStroke}
                strokeOpacity="0.16"
                strokeWidth="1.2"
              />
              <rect
                x="14"
                y="14"
                width="30"
                height="30"
                fill={p.patternFill}
                fillOpacity="0.18"
                stroke={p.patternStroke}
                strokeOpacity="0.11"
                strokeWidth="0.9"
              />
              {/* Subtle club / diamond medallion */}
              <circle cx="29" cy="24" r="3.4" fill={p.patternStroke} fillOpacity="0.13" />
              <circle cx="24" cy="31" r="3.4" fill={p.patternStroke} fillOpacity="0.13" />
              <circle cx="34" cy="31" r="3.4" fill={p.patternStroke} fillOpacity="0.13" />
              <path d="M27.6 32 L30.4 32 L31.2 38 L26.8 38 Z" fill={p.patternStroke} fillOpacity="0.12" />
              <circle cx="0" cy="0" r="2.2" fill={p.patternStroke} fillOpacity="0.12" />
            </pattern>

            {/* Center spotlight under closed/open/finish slots */}
            <radialGradient id={id('centerSpot')} cx="50%" cy="48%" r="36%">
              <stop offset="0%" stopColor="#3ad187" stopOpacity="0.16" />
              <stop offset="55%" stopColor="#1ca160" stopOpacity="0.06" />
              <stop offset="100%" stopColor="#000000" stopOpacity="0" />
            </radialGradient>

            {/* Inner vignette shadow inside the felt */}
            <radialGradient id={id('feltVignette')} cx="50%" cy="56%" r="54%">
              <stop offset="58%" stopColor="#000000" stopOpacity="0" />
              <stop offset="86%" stopColor="#000000" stopOpacity="0.22" />
              <stop offset="100%" stopColor="#000000" stopOpacity="0.54" />
            </radialGradient>

            {/* Dark shadow under the outer table */}
            <filter id={id('tableShadow')} x="-8%" y="-10%" width="116%" height="124%">
              <feDropShadow dx="0" dy="22" stdDeviation="20" floodColor="#000000" floodOpacity="0.78" />
              <feDropShadow dx="0" dy="6" stdDeviation="8" floodColor="#000000" floodOpacity="0.55" />
            </filter>

            {/* Crisp recessed shadow cast by wood rail onto the green felt */}
            <filter id={id('feltInset')} x="-4%" y="-4%" width="108%" height="108%">
              <feOffset dx="0" dy="10" />
              <feGaussianBlur stdDeviation="12" result="blur" />
              <feComposite operator="out" in="SourceGraphic" in2="blur" result="inverse" />
              <feFlood floodColor="#000000" floodOpacity="0.72" result="color" />
              <feComposite operator="in" in="color" in2="inverse" result="shadow" />
              <feComposite operator="over" in="shadow" in2="SourceGraphic" />
            </filter>

            {/* Soft shadow under the dealer & notch */}
            <radialGradient id={id('dealerShadow')} cx="50%" cy="50%" r="50%">
              <stop offset="0%" stopColor="#000000" stopOpacity="0.55" />
              <stop offset="65%" stopColor="#000000" stopOpacity="0.22" />
              <stop offset="100%" stopColor="#000000" stopOpacity="0" />
            </radialGradient>

            <clipPath id={id('outerClip')}>
              <path d={OUTER_WOOD_PATH} />
            </clipPath>

            <clipPath id={id('feltClip')}>
              <path d={FELT_PATH} />
            </clipPath>
          </defs>

          {/* 1. Transparent backdrop so the full-screen casino carpet shows seamlessly edge-to-edge */}

          {/* 2. Mahogany Outer Table Body with drop shadow */}
          <g filter={`url(#${id('tableShadow')})`}>
            <path d={OUTER_WOOD_PATH} fill={`url(#${id('woodOuter')})`} />
          </g>

          {/* Wood grain overlay & outer bevel highlight */}
          <g clipPath={`url(#${id('outerClip')})`}>
            <rect width="1746" height="901" fill={`url(#${id('woodGrain')})`} />
            {/* Side specular warmth matching top sconces */}
            <ellipse cx="160" cy="480" rx="180" ry="320" fill="#d97b29" fillOpacity="0.12" />
            <ellipse cx="1586" cy="480" rx="180" ry="320" fill="#d97b29" fillOpacity="0.12" />
            {/* Soft lower front rim darken for 3D thickness */}
            <rect x="0" y="790" width="1746" height="120" fill="#140401" fillOpacity="0.52" />
          </g>

          {/* Crisp outer rim stroke */}
          <path
            d={OUTER_WOOD_PATH}
            fill="none"
            stroke={`url(#${id('woodHighlight')})`}
            strokeWidth="5"
          />
          <path
            d={OUTER_WOOD_PATH}
            fill="none"
            stroke="#f5ba68"
            strokeOpacity="0.34"
            strokeWidth="1.5"
          />

          {/* Middle recessed dark mahogany step */}
          <path d={MID_BEVEL_PATH} fill="#361104" fillOpacity="0.7" />
          <path
            d={MID_BEVEL_PATH}
            fill="none"
            stroke="#b5591c"
            strokeOpacity="0.38"
            strokeWidth="2.5"
          />

          {/* Lacquered specular sheen along curved wood shoulders */}
          <path
            d="M 190 318 C 232 232, 286 208, 342 206"
            fill="none"
            stroke="#ffbe73"
            strokeOpacity="0.32"
            strokeWidth="3.2"
            strokeLinecap="round"
          />
          <path
            d="M 1556 318 C 1514 232, 1460 208, 1404 206"
            fill="none"
            stroke="#ffbe73"
            strokeOpacity="0.32"
            strokeWidth="3.2"
            strokeLinecap="round"
          />

          {/* 3. Brushed Brass / Gold Bevel Molding */}
          <path d={GOLD_LIP_PATH} fill={`url(#${id('brassGrad')})`} />
          <path
            d={GOLD_LIP_PATH}
            fill="none"
            stroke={`url(#${id('brassRim')})`}
            strokeWidth="4.5"
          />
          <path
            d={GOLD_LIP_PATH}
            fill="none"
            stroke="#3d2204"
            strokeOpacity="0.65"
            strokeWidth="1.6"
          />

          {/* Extra bright gold sheen along top dealer notch curve */}
          <path
            d={TOP_NOTCH_GOLD_HIGHLIGHT}
            fill="none"
            stroke="#fff3c4"
            strokeOpacity="0.62"
            strokeWidth="2.6"
            strokeLinecap="round"
          />

          {/* 4. Recessed Emerald Felt Surface */}
          <g clipPath={`url(#${id('feltClip')})`}>
            <path d={FELT_PATH} fill={`url(#${id('feltGrad')})`} />
            <rect x="140" y="250" width="1466" height="520" fill={`url(#${id('feltPat')})`} />
            <ellipse cx="873" cy="495" rx="540" ry="215" fill={`url(#${id('centerSpot')})`} />
            <rect x="140" y="250" width="1466" height="520" fill={`url(#${id('feltVignette')})`} />
            {/* Cast shadow directly behind the dealer's notch and arms */}
            <ellipse cx="873" cy="316" rx="188" ry="62" fill={`url(#${id('dealerShadow')})`} />
            {/* Inset rail shadow around full felt perimeter */}
            <path
              d={FELT_PATH}
              fill="none"
              stroke="#010a05"
              strokeWidth="26"
              strokeOpacity="0.62"
            />
            <path
              d={FELT_PATH}
              fill="none"
              stroke="#000000"
              strokeWidth="10"
              strokeOpacity="0.48"
            />
          </g>

          {/* Razor-thin gold inner pinstripe right on felt edge */}
          <path
            d={FELT_PATH}
            fill="none"
            stroke="#f7d27c"
            strokeOpacity="0.32"
            strokeWidth="1.4"
          />

          {/* 5. Glossy Burgundy Leather Padded Armrests */}
          {/* Top-Left Armrest */}
          <g>
            <rect x="342" y="198" width="298" height="54" rx="12" ry="12" fill="#180404" opacity="0.55" />
            <rect
              x="342"
              y="194"
              width="298"
              height="52"
              rx="12"
              ry="12"
              fill={`url(#${id('leatherTop')})`}
              stroke="#240606"
              strokeWidth="2"
            />
            <line
              x1="356"
              y1="201"
              x2="626"
              y2="201"
              stroke="#d98b8b"
              strokeOpacity="0.38"
              strokeWidth="2.2"
              strokeLinecap="round"
            />
            <line
              x1="356"
              y1="242"
              x2="626"
              y2="242"
              stroke="#e5b04d"
              strokeOpacity="0.28"
              strokeWidth="1.4"
              strokeLinecap="round"
            />
          </g>

          {/* Top-Right Armrest */}
          <g>
            <rect x="1106" y="198" width="298" height="54" rx="12" ry="12" fill="#180404" opacity="0.55" />
            <rect
              x="1106"
              y="194"
              width="298"
              height="52"
              rx="12"
              ry="12"
              fill={`url(#${id('leatherTop')})`}
              stroke="#240606"
              strokeWidth="2"
            />
            <line
              x1="1120"
              y1="201"
              x2="1390"
              y2="201"
              stroke="#d98b8b"
              strokeOpacity="0.38"
              strokeWidth="2.2"
              strokeLinecap="round"
            />
            <line
              x1="1120"
              y1="242"
              x2="1390"
              y2="242"
              stroke="#e5b04d"
              strokeOpacity="0.28"
              strokeWidth="1.4"
              strokeLinecap="round"
            />
          </g>

          {/* Bottom Split Leather Armrest */}
          <g>
            <rect x="282" y="772" width="1182" height="64" rx="10" ry="10" fill="#0c0202" opacity="0.6" />
            {/* Left cushion */}
            <rect
              x="284"
              y="768"
              width="587"
              height="62"
              rx="8"
              ry="8"
              fill={`url(#${id('leatherBot')})`}
              stroke="#1b0505"
              strokeWidth="2"
            />
            {/* Right cushion */}
            <rect
              x="875"
              y="768"
              width="587"
              height="62"
              rx="8"
              ry="8"
              fill={`url(#${id('leatherBot')})`}
              stroke="#1b0505"
              strokeWidth="2"
            />
            {/* Center seam shadow */}
            <line x1="873" y1="770" x2="873" y2="828" stroke="#0d0202" strokeWidth="4" />
            {/* Subtle top leather sheen */}
            <line
              x1="298"
              y1="776"
              x2="862"
              y2="776"
              stroke="#d48484"
              strokeOpacity="0.24"
              strokeWidth="2"
              strokeLinecap="round"
            />
            <line
              x1="884"
              y1="776"
              x2="1448"
              y2="776"
              stroke="#d48484"
              strokeOpacity="0.24"
              strokeWidth="2"
              strokeLinecap="round"
            />
            {/* Brass trim along top of bottom armrests */}
            <line
              x1="286"
              y1="766"
              x2="1460"
              y2="766"
              stroke="#e5b04d"
              strokeOpacity="0.32"
              strokeWidth="1.6"
            />
          </g>
        </svg>
      </div>
    );
  },
);

CasinoTableSurface.displayName = 'CasinoTableSurface';
