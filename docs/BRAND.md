<p align="center">
  <img src="design/logo-banner.png" alt="Orbit" width="720">
</p>

<h1 align="center">Orbit brand guide</h1>
<p align="center"><b>Connected. Together.</b></p>

This page shows how Orbit looks and where each piece is used in the apps. The full screen-by-screen design is in [UI_SPEC.md](UI_SPEC.md); this is the short visual reference.

---

## Logo

The mark is a planet with a ring and a four-point star. Use the real artwork only. The files below have a transparent background and are meant for dark surfaces.

| File | Use | Preview |
|---|---|---|
| [`branding/orbit-lockup.png`](../branding/orbit-lockup.png) | Mark with wordmark: About pages, desktop sidebar, onboarding welcome, README | <img src="../branding/orbit-lockup.png" alt="Orbit lockup" width="220"> |
| [`branding/orbit-mark.png`](../branding/orbit-mark.png) | Mark alone: Android Home header, desktop Home, small spaces | <img src="../branding/orbit-mark.png" alt="Orbit mark" width="110"> |
| [`branding/icons/orbit-512.png`](../branding/icons/orbit-512.png) (also 256, 128, 64, 48) | App icon: mark on a rounded dark square, installed as the desktop icon | <img src="../branding/icons/orbit-512.png" alt="Orbit app icon" width="80"> |
| [`docs/design/logo-icon.png`](design/logo-icon.png) and [`logo-banner.png`](design/logo-banner.png) | Master artwork the files above were cut from | |

The Android launcher icon uses the same mark (`android/src/main/res/drawable-nodpi/ic_launcher_foreground.png`) on the `#07060D` background.

**Rules**

- Keep clear space around the logo equal to the height of the "O" in the wordmark.
- Do not recolour, stretch, rotate or add effects. Do not put it on a light background; the wordmark is white.
- Do not use [`logo-banner-glow-offsystem.png`](design/logo-banner-glow-offsystem.png). Its glow and cyan are not part of the brand.
- `branding/orbit-mark.svg` is an older simplified redraw. It is kept for the Windows icon script only; do not use it in new work.
- Orbit shares no branding with KDE Connect.

---

## Colour

![Orbit colour palette](../branding/orbit-palette.png)

Flat fills only. Violet is the one accent; green, amber and red mean status and nothing else. Text on a filled accent is white on **accentStrong**, never on accent (4.2:1 versus 5.7:1).

| Pair | Contrast |
|---|---|
| text on background | 17.0 : 1 |
| textMuted on surface | 6.8 : 1 |
| accentLight on surface | 7.9 : 1 |
| white on accentStrong | 5.7 : 1 |

Contrast ratios were computed from the hex values with the WCAG formula.

---

## Type, shape and spacing

| | Android | Desktop |
|---|---|---|
| Font | Roboto (system) | System sans, nothing bundled |
| Scale | Display 28, Title 20, Section 16, Body 14, Caption 12 (sp) | Same sizes in px |
| Radius | Card 14, button 10, pill 999, dialog 16 | Same |
| Spacing | 4-point grid: 4, 8, 12, 16, 24, 32 | Same |
| Touch / click target | 48 dp | 32 px |

---

## Icons

One outline set, 1.5 stroke, round caps, tinted by the colour tokens. Android draws them from [`OrbitIcons.kt`](../android/src/main/java/app/orbit/android/ui/theme/OrbitIcons.kt); the desktop uses the matching GTK symbolic icons.

![Orbit icon set](../branding/orbit-icons.png)

Text glyphs (arrows, dots, ticks) are never used as icons.

---

## Where it appears

| Place | What is shown |
|---|---|
| Android Home header | Mark, with the connection state as a status pill |
| Android About and setup guide | Lockup |
| Android launcher | Mark on the dark background |
| Desktop sidebar | Lockup |
| Desktop Home | Mark beside the connection summary |
| Desktop About | Lockup |
| Desktop window and menu entry | App icon |

---

## Principles

1. Utility first: every screen says what is connected, what you can do, and what just happened.
2. Calm: no decorative gradients, glow or blur. Animation only for progress and state changes.
3. Light on resources: the desktop target is an older PC, so flat surfaces and no animated backgrounds.
4. Same words and meanings on both devices, with layouts native to each.
