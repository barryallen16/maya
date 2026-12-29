# Maya design system

## Palette
- Base canvas (`--bg`): `#0E0F12` (obsidian, never `#000000`)
- Secondary surface (`--surface`): `#15171C`
- Elevated surface (`--surface-hi`): `#1D2027`
- Hairline divider (`--divider`): `#262A33`
- Strong divider (`--divider-strong`): `#363C49`
- Primary ink (`--ink`): `#F5F4F0` (warm off-white)
- Secondary ink (`--muted`): `#A3A7B0` (WCAG AA on `#0E0F12` and `#15171C`)
- Accent (`--accent`): `#6B8FD6` (single accent, 56.5% HSL saturation, 5.9:1 against `#0E0F12`)
- Accent hover (`--accent-hover`): `#82A2E0`
- Accent ink (`--accent-ink`): `#0E0F12`
- Accent soft (`--accent-soft`): `color-mix(in oklab, #6B8FD6 14%, #15171C)`
- Semantic ok (`--ok`): `#4ADE80`
- Semantic warn (`--warn`): `#FBBF24`
- Semantic danger (`--danger`): `#FCA5A5`
- Semantic danger surface (`--danger-bg`): `#2A1417`
- Focus ring (`--focus`): `#FBBF24`

## Typography
- Display font: `Space Grotesk Local` (`fonts/space_grotesk_medium.ttf`, weights 500-700)
- Body font: `DM Sans Local` (`fonts/dm_sans_regular.ttf` 400, `fonts/dm_sans_medium.ttf` 500-700)
- Monospace font: `ui-monospace, SFMono-Regular, Menlo, Consolas, monospace`
- Headline scale: `clamp(2.4rem, 4.8vw, 3.8rem)`, line-height `1.04`, tracking `-0.03em`
- Section heading scale: `clamp(1.7rem, 3vw, 2.25rem)`, line-height `1.1`, tracking `-0.025em`
- Body size: `1rem` (`16px`), line-height `1.6`
- Inputs on mobile: `max(1rem, 1em)` to prevent iOS auto-zoom
- Tabular numerals on clocks, timers, traces, and benchmarks

## Layout rhythm
- Max container width: `1120px` with `16px` mobile / `32px` desktop inline gutters
- Hero: left-aligned asymmetric 2-column grid (`1fr` copy column beside `minmax(320px, 420px)` live phone-frame interactive demo)
- Above-the-fold fit: hero headline, outcome line, single primary CTA, compact preset row, and live phone-frame demo visible inside `100dvh` on desktop
- Phone frame: `border-radius: 36px`, subtle outer bezel ring (`#262A33`), dark inner screen (`#121419`), dynamic island notch, status bar with live clock and mode pill
- Compatibility strip: compact 2-column comparison (Browser vs Android APK) directly below the hero band
- Media band: 2-column asymmetric split pairing vertical phone capture video (`maya-demo.mp4`) with launch film (`maya-launch.mp4`) and 4-column benchmark bar
- Install band: 2-column grid for APK download and wasmdroid VM test, plus collapsible screenshot guides
- Models band: horizontally scrollable bordered table plus 2-column Works today / Not yet lists
- Collapse all multi-column grids to single column below `920px`

## Mascot moods
- `idle`: `img/maya_mascot_noborder.png`
- `listening`: `img/maya_listening_noborder.png`
- `thinking`: `img/maya_thinking_noborder.png`
- `confirm`: `img/maya_confirm_noborder.png`
- `done`: `img/maya_done_noborder.png`
- `guard`: `img/maya_guard_noborder.png`
- `error`: `img/maya_error_noborder.png`

## Anti-slop rules
- Zero `#000000` pure black backgrounds
- Zero purple or blue neon glows or colored halo shadows on dark surfaces
- Zero glassmorphism cards with blurred translucent backgrounds
- Zero decorative emojis in headings or labels
- Zero generic 3-column equal card grids or centered hero templates
- Zero filler scroll instructions or bouncing chevrons

## Interaction and motion
- Easing tokens: `--ease-out: cubic-bezier(0.23, 1, 0.32, 1)`, `--ease-in-out: cubic-bezier(0.77, 0, 0.175, 1)`
- Transitions list exact properties (`transform`, `opacity`, `color`, `background-color`, `border-color`), never `transition: all`
- UI transitions stay under `300ms` (`120-260ms`)
- Active press feedback: `:active { transform: scale(0.97); }`
- Hover states gated behind `@media (hover: hover) and (pointer: fine)`
- Tap targets at least `44px` (`48px` on coarse pointers)
- Mobile baseline: `-webkit-tap-highlight-color: transparent`, `touch-action: manipulation`, `user-select: none` on controls, `overscroll-behavior: contain` on scrollable panels and dialogs
- `prefers-reduced-motion: reduce` keeps gentle color and opacity transitions while removing movement, scale, and smooth scroll
