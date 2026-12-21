# ديوني — design spec (direction «الشبح بيحكي»)

Handoff sheet for the web build, then the Kotlin Compose build. Every number here is the
number the nine rendered screens were built from, so nothing has to be measured off an image.

## 0. How to read it

- **Unit of truth is `rem`.** The live المصاريف app sets `html{font-size: clamp(15.6px, 100vw*16/360, 19.1px)}`,
  which is `17.33px` at a 390px viewport. Doyouni uses the same root, so both apps scale together on
  every phone width. The `px` column is that rem at 390px wide — use it for Compose (`dp`/`sp`).
- **RTL everywhere.** `dir="rtl"` on `<html>`. Use logical properties in CSS
  (`padding-inline`, `margin-inline-start`, `border-inline-start`); in Compose use
  `LayoutDirection.Rtl` and `start`/`end` padding. All screenshots are RTL.
- **Grid:** screen width 390, side gutter `1.25rem` (21.7px). Nothing sits closer than 21.7px to a side edge
  except the bottom dock (19.9px) and the sheet (21.7px).
- Font: **Alexandria** 400 / 500 / 600 / 700 (Google Fonts). No other family, no emoji, all icons are inline SVG.

## 1. Colour tokens

| token | hex | where |
|---|---|---|
| `--bg` | `#F0F4F8` | app background, every screen |
| `--card` | `#FFFFFF` | cards, bubbles, sheets, dock, inputs |
| `--ink` | `#1F2933` | titles, body text, amounts |
| `--navy` | `#3D5A78` | primary button, active pill, user chat bubble, icons |
| `--navy-2` | `#47627F` | secondary icon colour, small dot |
| `--muted` | `#93A0AC` | secondary text, placeholders, inactive dock |
| `--label` | `#8A97A5` | field labels |
| `--body-2` | `#5C6875` | soft button text, inactive segment text, pill text |
| `--line` | `#D9E0E7` | hairline dividers inside cards |
| `--border` | `#D3DCE4` | pill border, tile border |
| `--field-border` | `#E4EAF0` | input / select / segment borders |
| `--note-border` | `#E1E8EF` | note card and plan-strip border |
| `--field` | `#F7FAFD` | input, select, segment track, plan strip background |
| `--soft` | `#F4F7FA` | soft button, icon chip, close button background |
| `--dash` | `#CDD3DC` | sheet drag handle |
| `--rose` | `#C0392B` | "فلوس عليك" arrow, destructive only |
| `--rose-soft` | `#FBEDEA` | chip behind the rose arrow |
| `--tint` | `#EDF2F7` | chip behind the navy arrow |
| `--day` | `#A6B1BC` | unused in these nine screens, kept from المصاريف |
| `--on-navy` | `#FFFFFF` | text and icons on navy |
| `--scrim` | `rgba(31,41,51,.40)` | sheet backdrop over the blurred screen |

Blur behind a sheet: `filter: blur(3px)` on the underlying screen, then the scrim above it.

## 2. Type scale

| role | rem | px @390 | weight | line-height | tracking |
|---|---|---|---|---|---|
| Screen title (`ديوني`, `الشبح`, sheet titles) | 0.95 | 16.5 | 700 | 1.3 | -1% |
| Sheet title | 0.9 | 15.6 | 700 | 1.3 | -1% |
| Header subtitle | 0.6 | 10.4 | 500 | 1.5 | 0 |
| Bubble label (`الشبح`) | 0.62 | 10.7 | 500 | 1.5 | 0 |
| Bubble text | 0.82 | 14.2 | 600 | 1.85 | 0 |
| Bubble secondary line | 0.76 | 13.2 | 500 | 1.85 | 0 |
| Strip number | 0.95 | 16.5 | 700 | 1.2 | -1% |
| Strip label | 0.58 | 10.1 | 500 | 1.4 | 0 |
| Card label / muted caption | 0.64 | 11.1 | 500 | 1.6 | 0 |
| Pill label | 0.66 | 11.4 | 500 / 600 on | 1.4 | 0 |
| Field label | 0.66 | 11.4 | 600 | 1.5 | 0 |
| Input value / placeholder | 0.78 | 13.5 | 500 | 1.5 | 0 |
| Numeric input | 0.9 | 15.6 | 700 | 1.4 | 0 |
| Segment label | 0.7 | 12.1 | 500 / 600 on | 1.4 | 0 |
| Date value | 0.72 | 12.5 | 600 | 1.4 | 0 |
| Select value | 0.72 | 12.5 | 600 | 1.4 | 0 |
| Toggle label | 0.76 | 13.2 | 600 | 1.4 | 0 |
| Note / warning text | 0.64 | 11.1 | 500 | 1.95 | 0 |
| Hint line (priority note) | 0.58 | 10.1 | 500 | 1.8 | 0 |
| Tile label | 0.63 | 10.9 | 500 / 700 on | 1.4 | 0 |
| Day chip | 0.72 | 12.5 | 600 | 1 | 0 |
| Primary button | 0.86 | 14.9 | 600 | 1 | 0 |
| Soft / solid row button | 0.78 | 13.5 | 600 | 1 | 0 |
| Ghost button (`إلغاء`) | 0.84 | 14.6 | 500 | 1 | 0 |
| Chat message | 0.72 | 12.5 | 500 | 1.95 | 0 |
| Plan number | 0.74 | 12.8 | 700 | 1.2 | -1% |
| Plan label | 0.52 | 9 | 500 | 1.3 | 0 |
| Dock label | 0.58 | 10.1 | 500 / 700 on | 1.4 | 0 |
| Currency suffix `ج.م` | 0.55 | 9.5 | 600 | 1 | 0 |

## 3. Radii

| token | rem | px @390 | used on |
|---|---|---|---|
| pill | 1.6875 | 29.2 | primary button, `تم`, sheet footer button |
| sheet | 1.5 | 26 | bottom sheet top corners |
| dock | 1.7 / 1.7 / 0 / 0 | 29.5 | bottom dock top corners |
| card | 1.15 | 19.9 | strip, bubble, chat bubble |
| chip | 1 | 17.3 | tiles, note card |
| input | 0.95 | 16.5 | inputs, selects, date boxes, toggle |
| segment | 1.1 outer / 0.9 inner | 19.1 / 15.6 | segmented control |
| row | 1.45 | 25.1 | soft / solid row buttons |
| day chip | 0.7 | 12.1 | 2,3,5,7,10,1 chips |
| bubble tail | 0.2 | 3.5 | square rotated 45° behind the bubble |
| bubble corner (chat) | 0.4 | 6.9 | the tightened corner of a chat bubble |
| plan strip | 0.8 | 13.9 | numbers strip inside a bot bubble |
| circle | 50% | — | icon buttons, dock ghost chip, FAB, send, switch |

## 4. Borders

| where | width | colour |
|---|---|---|
| pill | 1px | `--border` |
| tile | 1px | `--field-border`; selected tile **1.6px** `--navy` |
| input, select, date box, toggle, segment track, soft row | 1px | `--field-border` |
| note card, plan strip | 1px | `--note-border` |
| divider inside strip / plan / list row | 1px inline-start | `--line` |
| dock / sheet | none | shadow only |
| icon buttons, cards, bubbles | none | shadow only |

## 5. Shadows

| token | value |
|---|---|
| L1 card / bubble / strip / dock ghost chip | `0 6.9px 21.7px rgba(31,41,51,.075)` |
| L1b dock ghost chip | `0 2.6px 6.9px rgba(31,41,51,.10)` |
| L2 dock (upwards) | `0 -6.9px 24.3px rgba(31,41,51,.08)` |
| L3 sheet (upwards) | `0 -17.3px 41.6px rgba(31,41,51,.22)` |
| L4 primary button | `0 8.7px 26px rgba(31,41,51,.16)` |
| L5 composer | `0 8.7px 26px rgba(31,41,51,.10)` |
| L6 FAB / send | `0 8.7px 24.3px rgba(31,41,51,.22)` plus `0 0 0 5.2px #FFFFFF` ring on the FAB |
| L7 segment selected | `0 4.3px 13.9px rgba(31,41,51,.14)` |
| L8 send button | `0 6.1px 17.3px rgba(31,41,51,.18)` |

## 6. Spacing per block

All values `padding` unless marked. `gap` is between siblings.

### App header (all screens)
- padding: `19.9 21.7 0 21.7`; align-items: `flex-start` (chat screen: `center`)
- title → subtitle gap: `2.1`
- icon buttons: `41.6 × 41.6` circle, gap `7.8`, icon `17.3`, stroke `1.8`

### Home — ghost + speech bubble
- stage margin-top: `-3.5`; ghost width `201` (centred)
- bubble: margin `-41.6 23.4 0 23.4`, width `100% - 46.8`, padding `12.5 17.3 13.9 17.3`
- tail: `14.6 × 14.6`, rotated 45°, top `-7.3`, radius `3.5`, centred
- label → text: `3.5`

### Home — totals strip
- margin `18.2 21.7 0 21.7`, padding `13 0`, radius `19.9`
- three equal columns, divider `1px --line` between them
- number → label gap: `5.2`

### Filter pills
- padding-top `18.2`, side `21.7`, gap `6.9`
- pill height `33.8`, padding `0 13.5`, gap inside `5.5`, dot `5.2`

### Search field (debt list)
- margin `19.1 21.7 0 21.7`, height `49.4`, padding `0 15.6`, icon → text gap `9.5`, radius `18.2`

### Bottom dock
- height `79.7`, padding `0 19.9 0 93.6` (the left 93.6 is the FAB zone)
- three tabs, each `60.7` wide, icon → label gap `4.2`
- ghost chip `26 × 26` circle, ghost image inside `33.8` wide (cropped by the circle)
- FAB: `53.7` circle, `19.9` from the start edge, raised `-20.8` above the dock, ring `5.2`

### Bottom sheet
- top offset `93.6` from the screen top; radius `26 26 0 0`; padding `8.7 21.7 0 21.7`
- drag handle `45.1 × 4.5`, radius `2.3`, margin `2.6 auto 9.5`
- header row: padding `1.7 0 5.2 0`; sheet ghost `35.5` wide; ghost → title gap `6.9`
- close button `36.4` circle
- footer: padding `18.2 0 19.9 0`, gap `8.7`; primary height `58.5`; ghost button width `76.3`

### Form rows
- field label margin `14.7 0 6.6 0`
- input height `49.4`, padding `0 14.7`, radius `16.5`, icon box `32.1` radius `10.4`, icon gap `8.7`
- gap between stacked field groups: `0` (the label margin is the rhythm)
- collapsible `خيارات إضافية` row: height `49.4`, margin-top `15.6`
- date row: two equal columns, gap `9.5`
- toggle row: height `49.4`; switch `40.7 × 23.4`, knob `18.5`, inset `2.4`
- auto-reminder row: height `49.4`, margin-top `9.5`
- priority segment: height `40.7` inside a track padded `4.2`
- hint under the segment: margin `6.9 2.6 0 2.6`
- tiles: 3 columns, gap `8.7`, tile height `70.2`, icon `19.1` (stroke 2), icon → label gap `5.5`
- day chips: gap `6.6`, chip `38.1 × 38.1`

### Reminders sheet
- note card: padding `12.1 14.7`, radius `17.3`, line-height `1.95`
- ghost `149` wide, bubble below it, gap `-27.7` (bubble overlaps the ghost)
- two stacked buttons: gap `9.5`, each height `58.5`

### Settings / account sheets
- note card as above
- stacked row buttons: gap `9.5`, height `53.7`, radius `25.1`
- account: email field, password field, then gap `19.1` before the three buttons

### Chat
- header avatar `41.6` circle, ghost image inside `51.1` wide
- thread padding `3.5 21.7 0 21.7`, gap `9.5`
- partner ghost `107.4` wide, centred
- message max-width `83%`, padding `10.7 14.7`, radius `19.9`, tightened corner `6.9`
- bot bubble: white, shadow L1, on the right (start); user bubble: navy, on the left (end)
- plan strip inside a bot bubble: margin-top `8.7`, padding `7.8 0`, radius `13.9`
- composer: margin `12.1 21.7 114.4 21.7`, height `55.5`, radius `27.7`, padding `0 17.3 0 6.1`
- send button `45.1` circle
- the 114.4 bottom margin is what keeps the composer clear of the dock and the FAB

## 7. Icons

Inline SVG, `viewBox 0 0 24 24`, `fill:none`, `stroke:currentColor`, `stroke-width 1.8`,
`stroke-linecap:round`, `stroke-linejoin:round`. Size `17.3` (1rem) everywhere except
category tiles (`19.1`, stroke `2`) and the send arrow (`stroke-width 2`).

## 8. Ghost artwork

- Source: the character sheet `cast-08-ghost.jpg` (1100×1100).
- Crop used: `x 170..930, y 120..1000` → 760×880.
- White balance: divide each channel by the sheet background `(245,244,242)` and clip, so the
  background becomes exactly `#FFFFFF`.
- Web: place that image over the page background with `mix-blend-mode: multiply`. The white
  background then disappears into `--bg` with no cut-out edges, which is why the ghost floats on
  every screen. Sizes used: `201` (home), `149` (reminders), `107.4` (chat), `35.5` (sheet header),
  `33.8` inside the dock chip, `51.1` inside the chat header avatar.
- Compose: the same crop as a PNG. Either pre-multiply it against `--bg` in the asset, or draw it
  with `BlendMode.Multiply`. Do not key out the background with a colour threshold — the ghost is
  the same tone as its backdrop and a threshold eats the body.

## 9. Screen sizes rendered

| screen | file | px |
|---|---|---|
| home | 01-home.png | 390 × 844 |
| debt list | 02-debts-list.png | 390 × 844 |
| add debt | 03-add-debt.png | 390 × 1131 |
| category picker | 04-category-picker.png | 390 × 844 |
| reminders | 05-reminders.png | 390 × 844 |
| reminder settings | 06-reminder-settings.png | 390 × 1377 |
| settings | 07-settings.png | 390 × 963 |
| account link | 08-account-link.png | 390 × 844 |
| chat | 09-chat.png | 390 × 844 |

The three sheet screens that are taller than 844 (add debt, reminder settings, settings) are
content-height captures of the same sheet; on a device the sheet scrolls inside a 844 viewport.

## 10. CSS

```css
@import url('https://fonts.googleapis.com/css2?family=Alexandria:wght@400;500;600;700&display=swap');

:root{
  /* colour */
  --bg:#F0F4F8; --card:#FFFFFF; --ink:#1F2933; --navy:#3D5A78; --navy-2:#47627F;
  --muted:#93A0AC; --label:#8A97A5; --body-2:#5C6875; --line:#D9E0E7; --border:#D3DCE4;
  --field-border:#E4EAF0; --note-border:#E1E8EF; --field:#F7FAFD; --soft:#F4F7FA;
  --dash:#CDD3DC; --rose:#C0392B; --rose-soft:#FBEDEA; --tint:#EDF2F7;
  --on-navy:#FFFFFF; --scrim:rgba(31,41,51,.40);

  /* radius */
  --r-pill:1.6875rem; --r-sheet:1.5rem; --r-dock:1.7rem; --r-card:1.15rem;
  --r-chip:1rem; --r-input:.95rem; --r-segment:1.1rem; --r-segment-inner:.9rem;
  --r-row:1.45rem; --r-day:.7rem; --r-plan:.8rem; --r-corner:.4rem;

  /* shadow */
  --shadow-card:0 .4rem 1.25rem rgba(31,41,51,.075);
  --shadow-dock:0 -.4rem 1.4rem rgba(31,41,51,.08);
  --shadow-sheet:0 -1rem 2.4rem rgba(31,41,51,.22);
  --shadow-primary:0 .5rem 1.5rem rgba(31,41,51,.16);
  --shadow-composer:0 .5rem 1.5rem rgba(31,41,51,.10);
  --shadow-fab:0 .5rem 1.4rem rgba(31,41,51,.22);
}

html{ font-size: clamp(15.6px, calc(100vw * 16 / 360), 19.1px); }
body{
  margin:0; background:var(--bg); color:var(--ink); direction:rtl;
  font-family:'Alexandria', system-ui, sans-serif; -webkit-font-smoothing:antialiased;
}
.screen{ width:390px; min-height:844px; display:flex; flex-direction:column; background:var(--bg); }
```

## 11. Compose

```kotlin
package app.doyouni.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// 390dp design canvas. All dp/sp below are the px values of the spec at that width.
object Doyouni {
    object Palette {
        val bg        = Color(0xFFF0F4F8)
        val card      = Color(0xFFFFFFFF)
        val ink       = Color(0xFF1F2933)
        val navy      = Color(0xFF3D5A78)
        val navy2     = Color(0xFF47627F)
        val muted     = Color(0xFF93A0AC)
        val label     = Color(0xFF8A97A5)
        val body2     = Color(0xFF5C6875)
        val line      = Color(0xFFD9E0E7)
        val border    = Color(0xFFD3DCE4)
        val fieldBorder = Color(0xFFE4EAF0)
        val noteBorder  = Color(0xFFE1E8EF)
        val field     = Color(0xFFF7FAFD)
        val soft      = Color(0xFFF4F7FA)
        val dash      = Color(0xFFCDD3DC)
        val rose      = Color(0xFFC0392B)
        val roseSoft  = Color(0xFFFBEDEA)
        val tint      = Color(0xFFEDF2F7)
        val onNavy    = Color(0xFFFFFFFF)
        val scrim     = Color(0x661F2933)
    }

    object Dimens {
        val gutter      = 21.7.dp
        val headerTop   = 19.9.dp
        val cardRadius  = 19.9.dp
        val sheetRadius = 26.dp
        val sheetTop    = 93.6.dp
        val pillRadius  = 29.2.dp
        val inputRadius = 16.5.dp
        val inputHeight = 49.4.dp
        val buttonHeight = 58.5.dp
        val rowButtonHeight = 53.7.dp
        val dockHeight  = 79.7.dp
        val fab         = 53.7.dp
        val iconButton  = 41.6.dp
        val icon        = 17.3.dp
        val hairline    = 1.dp
        val selectedBorder = 1.6.dp
    }

    object Type {
        val title = TextStyle(fontSize = 16.5.sp, fontWeight = FontWeight.Bold, lineHeight = 21.5.sp)
        val sheetTitle = TextStyle(fontSize = 15.6.sp, fontWeight = FontWeight.Bold, lineHeight = 20.3.sp)
        val subtitle = TextStyle(fontSize = 10.4.sp, fontWeight = FontWeight.Medium, lineHeight = 15.6.sp)
        val bubbleLabel = TextStyle(fontSize = 10.7.sp, fontWeight = FontWeight.Medium, lineHeight = 16.sp)
        val bubble = TextStyle(fontSize = 14.2.sp, fontWeight = FontWeight.SemiBold, lineHeight = 26.3.sp)
        val bubbleSecondary = TextStyle(fontSize = 13.2.sp, fontWeight = FontWeight.Medium, lineHeight = 24.4.sp)
        val fieldLabel = TextStyle(fontSize = 11.4.sp, fontWeight = FontWeight.SemiBold, lineHeight = 17.1.sp)
        val input = TextStyle(fontSize = 13.5.sp, fontWeight = FontWeight.Medium, lineHeight = 20.3.sp)
        val numericInput = TextStyle(fontSize = 15.6.sp, fontWeight = FontWeight.Bold, lineHeight = 21.8.sp)
        val pill = TextStyle(fontSize = 11.4.sp, fontWeight = FontWeight.Medium, lineHeight = 16.sp)
        val button = TextStyle(fontSize = 14.9.sp, fontWeight = FontWeight.SemiBold, lineHeight = 14.9.sp)
        val rowButton = TextStyle(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, lineHeight = 13.5.sp)
        val note = TextStyle(fontSize = 11.1.sp, fontWeight = FontWeight.Medium, lineHeight = 21.6.sp)
        val message = TextStyle(fontSize = 12.5.sp, fontWeight = FontWeight.Medium, lineHeight = 24.4.sp)
        val dockLabel = TextStyle(fontSize = 10.1.sp, fontWeight = FontWeight.Medium, lineHeight = 14.1.sp)
    }
}

```
