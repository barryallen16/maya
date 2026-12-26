# Maya design system spec

This spec sets one spacing, grid, typography, color, and responsive standard for Maya across Android screens, accessibility overlays, and any future companion dashboard.
Apple Human Interface Guidelines (HIG) provide the base priorities: usability first, clear safe areas, strong legibility, accessible touch targets, and type that scales without clipping.
All numeric tokens come from one 4dp/4px base scale, with an 8dp/8px primary rhythm for layout gaps.
Values like 2, 6, 10, 14, 18, 22, 28, and 36 are banned from layout spacing and corner radii.

## Sources synthesized

- Apple HIG (`developer.apple.com/design/human-interface-guidelines`): safe areas, layout margins, semantic text roles, Dynamic Type scaling up to 200%, 44x44pt minimum touch targets, and reduced-motion compliance.
- Microsoft Fluent 2 (`fluent2.microsoft.design`): 4px/4dp base unit and proximity hierarchy where space separates groups before borders do.
- Atlassian Design System (`atlassian.design`): 8px/8dp primary rhythm (`space.100`) and consistent vertical whitespace steps (`space.050` to `space.600`).
- IBM Carbon (`carbondesignsystem.com`): strict column structure built on an 8px mini unit, with predictable gutters and spacing tokens (`$spacing-02` to `$spacing-09`).
- Google Material 3 (`m3.material.io`): window size classes (`<600dp` compact, `600-839dp` medium, `840-1199dp` expanded), five named type roles (`display`, `headline`, `title`, `body`, `label`), 48x48dp minimum touch targets on Android, and `sp` font units.
- Ant Design (`ant.design`): 24-column grid mapping and `16 + 8n` gutter progression for wide desktop or dashboard layouts.

## Single spacing scale

Every margin, padding, gap, and icon nudge uses a named constant in `MayaTokens.kt`.
No raw odd integers appear in UI code.

| Token | Value | Atlassian | Carbon | Role |
| --- | --- | --- | --- | --- |
| `space0` | 0dp | `space.0` | none | Touching elements |
| `space1` | 4dp | `space.050` | `$spacing-02` | Tight internal pairing (label to hint, vertical chip pad) |
| `space2` | 8dp | `space.100` | `$spacing-03` | Adjacent controls, icon-to-text gap, minimum control separation |
| `space3` | 12dp | `space.150` | `$spacing-04` | Label to input, chip horizontal pad, compact vertical group gap |
| `space4` | 16dp | `space.200` | `$spacing-05` | Compact outer margin, card gap, card vertical pad, grid gutter |
| `space5` | 20dp | `space.250` | none | Card horizontal pad, comfortable button horizontal pad |
| `space6` | 24dp | `space.300` | `$spacing-06` | Medium outer margin, major section gap inside a card |
| `space8` | 32dp | `space.400` | `$spacing-07` | Expanded outer margin, bottom scroll breathing room, wide gutter |
| `space10` | 40dp | `space.500` | `$spacing-08` | Large empty-state or hero break on wide viewports |
| `space12` | 48dp | `space.600` | `$spacing-09` | Minimum interactive touch target height (`minTouch`) |

Structural rhythm rule: keep gaps inside a group at 4-12dp, gaps between groups at 16-24dp, and gaps between cards or major regions at 16dp on compact and 24dp on expanded screens.
Always put more space above a section label than below it.

## Corner radius scale

Radii follow the same 4dp grid.

| Token | Value | Use |
| --- | --- | --- |
| `radiusSm` | 12dp | Pressed pill deformation |
| `radiusMd` | 16dp | Text inputs and inner visual frames |
| `radiusLg` | 24dp | Cards, mascot badge, and confirm overlay |
| `radiusPill` | 999dp | Buttons, status chips, readiness pill, and model trace pill |

## Touch targets and interactive states

- Minimum interactive size is 48x48dp across every button, toggle, and overlay action (exceeds Apple HIG's 44pt floor and meets Material 3's 48dp requirement).
- Minimum gap between adjacent touch targets is 8dp (`space2`).
- Never lock buttons or toggles to fixed heights or narrow fixed widths.
Use `minHeight = 48dp`, `minWidth`, `WRAP_CONTENT`, and horizontal padding so `font_scale` at 1.3x or 2.0x never clips text.
- Every button gives press feedback (ripple plus optional scale/radius easing when reduced motion is off) and tactile haptic feedback on tap.

## Typography scale

Maya uses its four bundled fonts mapped to semantic roles in `sp` only.
The minimum text size anywhere in the app is 12sp.

| Role | Size | Font | Line height factor | Use |
| --- | --- | --- | --- | --- |
| `display` | 36sp | `comico_regular` | 1.1x | App title only |
| `headline` | 18sp | `comico_regular` | 1.2x | Card section headings (sized to fit 384dp screens cleanly at 1.0x and wrap cleanly at 1.3x+) |
| `title` | 16sp | `dm_sans_medium` | 1.3x | Primary row titles and overlay prompt message |
| `body` | 14sp | `dm_sans_regular` / `dm_sans_medium` | 1.35x | Descriptions, input text, row labels |
| `label` | 14sp | `space_grotesk_medium` | 1.2x | Buttons and readiness banner |
| `caption` | 12sp | `dm_sans_regular` / `space_grotesk_medium` | 1.25x | Status chips, helper hints, footer, and model trace pill |

Headings set `isAccessibilityHeading = true` on Android 9+ so screen readers can jump between sections.
Inputs set `labelFor` from their visible label or carry an explicit `contentDescription`.

## Color and contrast tokens

Contrast ratios were checked against WCAG 2.1 AA (4.5:1 normal text, 3.0:1 large text and interactive UI boundaries).

| Token | Hex | Role | Verified contrast |
| --- | --- | --- | --- |
| `maya_bg` | `#09318D` | App canvas | `cream` 11.44:1, `muted` 7.57:1 |
| `maya_surface` | `#07256C` | Cards and confirm overlay | `cream` 14.09:1, `muted` 9.32:1, `pink` 7.42:1 |
| `maya_surface_hi` | `#0B379C` | Inputs and secondary buttons | `cream` 10.29:1, `muted` 6.80:1, `pink` 5.42:1 |
| `maya_primary_container` | `#1341A8` | Active toggles, ready banner, saved chips | `cream` 8.94:1, `cream_btn` 5.19:1 |
| `maya_pink_container` | `#4C1022` | Pending setup banner and warning chips | `cream` 14.95:1, `pink` 7.88:1 |
| `maya_cream` | `#FFFFFF` | Primary text | 8.94:1 to 14.95:1 across surfaces |
| `maya_cream_btn` | `#C8BFF2` | Primary button fill and active chip/toggle foreground | `ink` 10.65:1; on `primary_container` 5.19:1; on `surface_hi` 5.97:1 |
| `maya_pink` | `#FCA5A5` | Error, stop, and pending setup text | 5.42:1 to 7.88:1 across dark surfaces |
| `maya_muted` | `#D4CEF0` | Secondary copy and hints | 6.80:1 to 9.32:1 across surfaces |
| `maya_ink` | `#041236` | Text on light primary button fills | 10.65:1 on `cream_btn` |
| `maya_divider` | `#2B59C3` | Subtle decorative hairline strokes | 2.23:1 on `surface` (decorative only) |
| `maya_focus_border` | `#618AE6` | Input focus border and interactive outlines | 4.22:1 on `surface`, 3.08:1 on `surface_hi` |

Upgrading `maya_cream_btn` from `#9D91CC` to `#C8BFF2` fixes the previous AA failure on active toggles and chips (3.13:1 up to 5.19:1 on `primary_container`, 3.60:1 up to 5.97:1 on `surface_hi`).
Adding `maya_focus_border` (`#618AE6`) gives keyboard and touch focus outlines at least 3.08:1 contrast on inputs and outlined overlay actions.
System bars stay dark navy with white icons (`APPEARANCE_LIGHT_STATUS_BARS = 0` and `APPEARANCE_LIGHT_NAVIGATION_BARS = 0`).

## Responsive layout and grid rules

Maya uses Material 3 window size classes for layout adaptation and safe-area inset padding from `WindowInsets.Type.systemBars() | displayCutout() | ime()`.

| Breakpoint | Width | Outer margin | Container max width | Gutter | Android layout | Companion dashboard grid |
| --- | --- | --- | --- | --- | --- | --- |
| Compact | `<600dp` | 16dp | full width | 16dp | 1 column | Ant `xs=24` / Carbon 4-col |
| Medium | `600-839dp` | 24dp | 600dp centered | 16dp | 1 column centered | Ant `md=12` / Carbon 8-col |
| Expanded | `>=840dp` | 32dp | 960dp centered | 24dp | Hero full width + 2 balanced card columns | Ant `lg=8` or `6` / Carbon 16-col |

Overlays apply the same rules:
- Confirm card enforces horizontal outer margins (`16dp` compact, capped at `560dp` width on tablets) and adds bottom `navigationBars` / `displayCutout` inset offsets so it never touches screen edges or hides behind gesture bars.
- Model trace pill uses top `statusBars` / `displayCutout` inset plus `8dp` breathing room instead of a hardcoded `44dp` offset.
- Floating mascot uses `56dp` (`space12 + space2`) diameter and snaps cleanly away from screen edges using `16dp` horizontal margin.

## Accessibility and motion checklist

- Apply `systemBars`, `displayCutout`, and `ime` insets to the scrollable root view so the keyboard and gesture indicator never overlap inputs or cards.
- Mark decorative elements (`readinessDot`, trace dot) as `IMPORTANT_FOR_ACCESSIBILITY_NO`.
- Give every toggle button a descriptive `contentDescription` and `stateDescription` (for example, "Hey Maya wake word, on").
- Disable animations when `ANIMATOR_DURATION_SCALE == 0` in both `MainActivity` and `OverlayController`.
- Keep all animations short (`100ms` press, `200ms` release) with exponential ease-out (`PathInterpolator(0.23f, 1f, 0.32f, 1f)`).
- Keep system Back navigation unmodified and never lock orientation.
