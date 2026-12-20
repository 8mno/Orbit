---
name: orbit-ui-ux
description: Use when designing or changing Orbit's interfaces - the GTK desktop window, Windows window and Android Compose screens - including layout, components, states, accessibility, motion and brand consistency.
---

# Orbit UI/UX and motion

Orbit has its own identity: a genuine desktop utility, dark, with violet accents, minimal clutter. Read `docs/UI_SPEC.md`, `docs/BRAND.md` and the mockups in `docs/design/` (`desktop-ui-mockup.png`, `mobile-ui-mockup.png`) before changing anything visible.

## Palette and rules (from `docs/CHATGPT_HANDOFF.md`)

bg #07060D, surface #100D1C, raised #181428, border #2A2342, accent #8B5CF6, accent-light #B794FA, accent-deep #4F46E5, text #EDEAF7, muted #9B96B3; online state is green. Use the real logo files in `branding/` and `docs/design/logo-icon.png`; `docs/design/logo-banner-glow-offsystem.png` is an old variant, do not use it.

Deliberate deviations from the mockups: no full-window wallpaper, no heavy glow, no animated gradients on desktop (old hardware); GTK3, not Electron; show only features that are really implemented, never invented numbers; Android uses normal system bars.

## Where code lives

Android: `ui/*.kt` (screens), `OrbitComponents.kt` (shared components), `theme/Theme.kt`, `theme/OrbitIcons.kt`. Desktop: `desktop/ui/orbit-ui.py` (about 3,340 lines, single-owner file), Windows `desktop/windows/orbit-win.py`.

## Standards

- Every screen has loading, empty, error and success states with real text that says what to do next.
- Reuse existing components. A new component is justified when three screens need it.
- Accessibility: contrast against the palette, touch targets at least 48 dp on Android, keyboard operation and visible focus on desktop, labels for icon-only buttons.
- Motion is functional (connection state, transfer progress) and short; respect the system reduced-motion setting; no animation that wakes the CPU while idle.
- Text is plain and for the owner, not for developers; Arabic and English names must display correctly.
- UI changes include a screenshot in the PR. Screenshots of the GTK window run under `xvfb-run`; if a screenshot cannot be produced, say so.

## Prohibited

Generic dashboard templates, gradients as decoration, mock data, new icon styles that clash with `OrbitIcons.kt`, editing `orbit-ui.py` while another task owns it.
