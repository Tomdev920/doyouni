# Doyouni web — design tokens, extracted from web/ghost.html

Every value below is read out of the shipped file `web/ghost.html` (the same build that is live at https://tomdev920.github.io/doyouni/web/ghost.html). Nothing here is rounded or summarised.

The page scales with one unit: `--u`. The root font size is `clamp(15.6px, 100vw*16/360, 19.1px)`, which is 17.33px at 390 wide, and `--u: 0.0576923rem` makes 1u equal exactly 1px at 390. So every `calc(N*var(--u))` in the file is N px on a 390 wide screen and scales with it.

## 1. Custom properties on :root

```css
:root{
--bg:#F0F4F8; --card:#FFFFFF; --ink:#1F2933; --navy:#3D5A78; --navy-2:#47627F;
  --muted:#93A0AC; --label:#8A97A5; --body-2:#5C6875; --line:#D9E0E7; --border:#D3DCE4;
  --field-border:#E4EAF0; --note-border:#E1E8EF; --field:#F7FAFD; --soft:#F4F7FA;
  --brown:#6B4226; --brown-bg:#F5E9DE; --green:#2FB57C; --green-bg:#E4F7EE; --green-d:#1E8F60;
  --coral:#FF5D6C; --coral-d:#E94A59; --coral-bg:#FFE9EB;
  --dash:#CDD3DC; --rose:#C0392B; --rose-soft:#FBEDEA; --tint:#EDF2F7;
  --on-navy:#FFFFFF; --scrim:rgba(31,41,51,.40);
  --r-pill:calc(29.2*var(--u)); --r-sheet:calc(26*var(--u)); --r-dock:calc(29.5*var(--u));
  --r-card:calc(19.9*var(--u)); --r-chip:calc(17.3*var(--u)); --r-input:calc(16.5*var(--u));
  --r-segment:calc(19.1*var(--u)); --r-segment-inner:calc(15.6*var(--u));
  --r-row:calc(25.1*var(--u)); --r-day:calc(12.1*var(--u)); --r-plan:calc(13.9*var(--u));
  --r-corner:calc(6.9*var(--u));
  --sh-card:0 calc(6.9*var(--u)) calc(21.7*var(--u)) rgba(31,41,51,.075);
  --sh-dock:0 calc(-6.9*var(--u)) calc(24.3*var(--u)) rgba(31,41,51,.08);
  --sh-sheet:0 calc(-17.3*var(--u)) calc(41.6*var(--u)) rgba(31,41,51,.22);
  --sh-primary:0 calc(8.7*var(--u)) calc(26*var(--u)) rgba(31,41,51,.16);
  --sh-composer:0 calc(8.7*var(--u)) calc(26*var(--u)) rgba(31,41,51,.10);
  --sh-fab:0 calc(8.7*var(--u)) calc(24.3*var(--u)) rgba(31,41,51,.22);
  --u:0.0576923rem;
}
```

## 2. Colours

Token, exact value, and the declarations that carry that exact value (a value match, not a semantic guess):

- `--bg` = `#F0F4F8` — referenced by no rule (declared only)
- `--card` = `#FFFFFF` — referenced by box-shadow @ .fab
- `--ink` = `#1F2933` — referenced by background @ .pill-github
- `--navy` = `#3D5A78` — referenced by no rule (declared only)
- `--navy-2` = `#47627F` — referenced by border-color @ .gh-composer .gh-input:focus
- `--muted` = `#93A0AC` — referenced by no rule (declared only)
- `--label` = `#8A97A5` — referenced by no rule (declared only)
- `--body-2` = `#5C6875` — referenced by color @ .gh-card.soft, color @ .gh-text.soft
- `--line` = `#D9E0E7` — referenced by no rule (declared only)
- `--border` = `#D3DCE4` — referenced by border @ .gh-composer .gh-input
- `--field-border` = `#E4EAF0` — referenced by no rule (declared only)
- `--note-border` = `#E1E8EF` — referenced by no rule (declared only)
- `--field` = `#F7FAFD` — referenced by no rule (declared only)
- `--soft` = `#F4F7FA` — referenced by no rule (declared only)
- `--brown` = `#6B4226` — referenced by no rule (declared only)
- `--brown-bg` = `#F5E9DE` — referenced by no rule (declared only)
- `--green` = `#2FB57C` — referenced by no rule (declared only)
- `--green-bg` = `#E4F7EE` — referenced by no rule (declared only)
- `--green-d` = `#1E8F60` — referenced by no rule (declared only)
- `--coral` = `#FF5D6C` — referenced by no rule (declared only)
- `--coral-d` = `#E94A59` — referenced by no rule (declared only)
- `--coral-bg` = `#FFE9EB` — referenced by no rule (declared only)
- `--dash` = `#CDD3DC` — referenced by no rule (declared only)
- `--rose` = `#C0392B` — referenced by no rule (declared only)
- `--rose-soft` = `#FBEDEA` — referenced by no rule (declared only)
- `--tint` = `#EDF2F7` — referenced by no rule (declared only)
- `--on-navy` = `#FFFFFF` — referenced by box-shadow @ .fab
- `--scrim` = `rgba(31,41,51,.40)` — referenced by no rule (declared only)

Raw colour literals used outside the tokens:

- `rgba(31,41,51,.10)` — box-shadow @ .tab .gchip
- `rgba(31,41,51,.14)` — box-shadow @ .gh-pill, box-shadow @ .seg-b.on
- `rgba(31,41,51,.2)` — box-shadow @ .sw::after
- `#EAEFF6` — background @ .btn-row.soft, background @ .card.comm .chip
- `#FFF` — background @ .gh-composer .gh-input, color @ .btn-row.solid, color @ .cpay, color @ .gh-composer .gh-mic, color @ .gh-me .gh-card, color @ .gh-me .gh-card.soft
- `rgba(61,90,120,.18)` — box-shadow @ .btn-row.solid, box-shadow @ .gh-me .gh-card
- `#FFF2CC` — background @ .sec.soonsec
- `#B7791F` — color @ .sec.soonsec .sec-h
- `rgba(31,41,51,.075)` — box-shadow @ .gh-bubble, box-shadow @ .gh-from .gh-card
- `#0F1720` — background @ .gh-card .code
- `#E9EFF5` — color @ .gh-card .code
- `#A6B1BC` — color @ .gh-time
- `#B7C3CE` — background @ .gh-typing i
- `#6B7F94` — background @ .pill-apps
- `#E2E5F6` — background @ .cbtn.ph
- `rgba(31,41,51,.18)` — box-shadow @ .send

## 3. Radii

```
50%                                            .act, .avatar, .fab, .gh-composer .gh-mic
var(--r-card)                                  .card, /* ---------- bubble ---------- */ .bub, /* ---------- totals strip ---------- */ .strip
calc(3.5*var(--u))                             .bub::before
var(--r-pill)                                  .btn-big, .btn-gh, .btn-pri, .pill
calc(18.2*var(--u))                            /* ---------- search ---------- */ .search
calc(12.1*var(--u))                            .chip
calc(3*var(--u))                               .pbar
inherit                                        .pbar i
var(--r-dock) var(--r-dock) 0 0                /* ---------- dock ---------- */ .dock
var(--r-sheet) var(--r-sheet) 0 0              .sheet
calc(2.3*var(--u))                             .grab
var(--r-row)                                   .btn-row
var(--r-input)                                 .autorow, .break, .coll, .comm-line
0                                              .inp .ibox
var(--r-segment)                               .seg
var(--r-segment-inner)                         .seg-b
calc(11.7*var(--u))                            .sw
var(--r-chip)                                  .note, .tile
var(--r-day)                                   .day
calc(12*var(--u))                              .cpay
calc(10*var(--u))                              .hist-i, .move .mv-ic
calc(16*var(--u))                              /* settings sheet buttons - the old app's .btn, same box */ .btn-row
calc(22*var(--u))                              .sec.shopsec, .sec.soonsec, /* home sections coloured by state - the old app's sec blocks */ .sec.vlsec
1.15rem                                        .gh-bubble, .gh-card
.22rem 0 0 0                                   .gh-bubble::before
.7rem                                          .gh-card .code
var(--r-plan)                                  .gh-card .gh-plan
1.1rem                                         .gh-pill
1.3rem                                         .gh-composer .gh-input
calc(10.4*var(--u))                            .cbtn
calc(27.7*var(--u))                            .composer
calc(14*var(--u))                              /* toast + dialog */ #toast
```

## 4. Borders and border widths

```
0                                                            .composer input, .gh-composer .gh-mic, .inp input, .ovinp
1px solid var(--border)                                      .btn-gh, .pill
1px solid var(--field-border)                                .autorow, .btn-big.soft, .btn-row.soft, .coll
1.6px solid var(--navy)                                      .tile.on
1px solid var(--note-border)                                 .break, .gh-card .gh-plan, .note
none                                                         .cpay, .sec-tg, /* settings sheet buttons - the old app's .btn, same box */ .btn-row
1px solid var(--border,#D3DCE4)                              .gh-composer .gh-input
```

## 5. Shadows (offset-x offset-y blur spread colour)

```
var(--sh-card)                                                         .avatar, .card, .icb, /* ---------- bubble ---------- */ .bub
var(--sh-dock)                                                         /* ---------- dock ---------- */ .dock
0 calc(2.6*var(--u)) calc(6.9*var(--u)) rgba(31,41,51,.10)             .tab .gchip
var(--sh-fab),0 0 0 calc(5.2*var(--u)) #FFFFFF                         .fab
var(--sh-sheet)                                                        .sheet
var(--sh-primary)                                                      .btn-big.solid, .btn-pri
0 calc(4.3*var(--u)) calc(13.9*var(--u)) rgba(31,41,51,.14)            .seg-b.on
0 1px 3px rgba(31,41,51,.2)                                            .sw::after
0 calc(6*var(--u)) calc(14*var(--u)) rgba(61,90,120,.18)               .btn-row.solid
none                                                                   .btn-row.soft
0 .4rem 1.25rem rgba(31,41,51,.075)                                    .gh-bubble, .gh-from .gh-card
0 .4rem 1.25rem rgba(61,90,120,.18)                                    .gh-me .gh-card
0 .25rem .7rem rgba(31,41,51,.14)                                      .gh-pill
var(--sh-composer)                                                     .composer
0 calc(6.1*var(--u)) calc(17.3*var(--u)) rgba(31,41,51,.18)            .send
```

## 6. Type

Font families:
```
'Alexandria',system-ui,sans-serif        body
inherit                                  .cpay, .gh-composer .gh-input, .sec-tg, /* settings sheet buttons - the old app's .btn, same box */ .btn-row
ui-monospace,SFMono-Regular,Menlo,Consolas,monospace .gh-card .code
```

Font sizes (in u, so px at 390 wide):
```
clamp(15.6px, calc(100vw * 16 / 360), 19.1px) html
calc(16.5*var(--u))                .hdr-h, .st-n
calc(10.4*var(--u))                .hdr-s, .hint, /* detail screen */ .slotline
calc(10.7*var(--u))                .bub-l
calc(14.2*var(--u))                .bub-t
calc(13.2*var(--u))                .autorow, .bub-s, .coll, .softrow, .tgl-t
calc(9.5*var(--u))                 .card-a small, .st-n small
calc(10.1*var(--u))                .card-cat, .card-sub, .chip, .hintline, .rem-item .rm-d
calc(11.4*var(--u))                .dlbl, .pill, /* ---------- form ---------- */ .lbl
calc(13.5*var(--u))                .btn-row, .card-p, .inp input, .perm-t, .search input
calc(12.4*var(--u))                .cpay, .det-acts .btn-row, .move .mv-t, .pitem .pav, .sec-h
calc(10.2*var(--u))                .move .mv-d, .sec-h .sec-s
calc(10.6*var(--u))                .card-a.sm
calc(8*var(--u))                   .card-a.sm small
calc(9.6*var(--u))                 .strip .st-n.sm
calc(15.6*var(--u))                .card-a, .inp.num input, .sh-t
calc(14.9*var(--u))                .btn-big, .btn-pri
calc(14.6*var(--u))                .btn-gh
16px                               .ovinp
calc(12.5*var(--u))                .composer input, .day, .inp .val, .link, .rem-item .rm-a
calc(12.1*var(--u))                .gh-card .gh-adv, .msg .adv, .seg-b, /* toast + dialog */ #toast
calc(10.9*var(--u))                .pgroup, .tile
calc(11.1*var(--u))                .note
calc(11.6*var(--u))                .comm-line .cl-t, .det-line, .hist-i, .perm-s
calc(14*var(--u))                  .comm-line .cl-v
calc(15*var(--u))                  /* settings sheet buttons - the old app's .btn, same box */ .btn-row
.66rem                             .gh-label
.94rem                             .gh-text
.9rem                              .gh-card
.7rem                              .gh-card .code
.6rem                              .gh-time
calc(12.8*var(--u))                .gh-card .gh-plan .p-n, .pitem .pn
calc(9*var(--u))                   .gh-card .gh-plan .p-l
.74rem                             .gh-pill
.86rem                             .gh-composer .gh-input
calc(11*var(--u))                  .pitem .pp
calc(9.4*var(--u))                 .prail button
```

Weights:
```
700          .card-a, .det-line b, .gh-card .gh-plan .p-n, .hdr-h, .inp.num input, .move .mv-t
500          .autorow b, .btn-gh, .bub-l, .bub-s, .card-cat, .card-sub
600          .autorow, .btn-big, .btn-pri, .btn-row, .bub-t, .card-a small
800          .comm-line .cl-v, .cpay
900          .sec-tg .cnt, /* settings sheet buttons - the old app's .btn, same box */ .btn-row
```

Line heights:
```
1.3            .card-a, .gh-card .gh-plan .p-l, .hdr-h
1.5            .bub-l, .gh-label, .hdr-s, /* ---------- form ---------- */ .lbl
1.85           .bub-s, .bub-t
1.2            .gh-card .gh-plan .p-n, .st-n
1.4            .card-p, .pill, .st-l, .tab
1.95           .hint, .note
1.15           .sh-t
1              .btn-big, .btn-gh, .btn-pri, .btn-row
1.8            .hintline
1.75           .gh-card .gh-adv, .gh-text, .msg .adv
1.72           .gh-card
1.65           .gh-card .code
1.7            .perm-s
```

Letter spacing:
```
-.01em           .card-a, .gh-card .gh-plan .p-n, .hdr-h, .sh-t
-.02em           .card-a.sm, .strip .st-n.sm
.02em            .gh-time
```

## 7. Transitions and animations

Transitions:
```
background .18s                                                  .sw
transform .18s                                                   .sw::after
transform .2s                                                    .coll svg, .sec-tg .chev
transform .14s ease                                              /* settings sheet buttons - the old app's .btn, same box */ .btn-row
transform .5s cubic-bezier(.22,.61,.36,1)                        .gh-scale
opacity .5s ease                                                 .ghostv
.2s                                                              /* toast + dialog */ #toast
```

Animations:
```
blink 1s ease-in-out infinite                .gh-typing i
```

Keyframes:

```css
@keyframes blink{0%,100%{opacity:.32;transform:translateY(0)}50%{opacity:1;transform:translateY(-2px)}}
```

## 8. Component measurements

- `.hdr-h` — margin:0; font-size:calc(16.5*var(--u)); font-weight:700; line-height:1.3; letter-spacing:-.01em
- `.hdr-s` — margin:calc(2.1*var(--u)) 0 0; font-size:calc(10.4*var(--u)); font-weight:500; line-height:1.5; color:var(--muted)
- `.icb` — width:calc(41.6*var(--u)); height:calc(41.6*var(--u)); border-radius:50%; background:var(--card); box-shadow:var(--sh-card); display:flex; align-items:center; justify-content:center; color:var(--navy-2)
- `.bub-t` — margin:calc(3.5*var(--u)) 0 0; font-size:calc(14.2*var(--u)); font-weight:600; line-height:1.85
- `.bub-s` — margin:0; font-size:calc(13.2*var(--u)); font-weight:500; line-height:1.85; color:var(--body-2)
- `.st-n` — font-size:calc(16.5*var(--u)); font-weight:700; line-height:1.2; letter-spacing:-.01em
- `.st-l` — margin-top:calc(5.2*var(--u)); font-size:calc(10.1*var(--u)); font-weight:500; line-height:1.4; color:var(--muted)
- `.pill` — flex:none; height:calc(33.8*var(--u)); padding:0 calc(13.5*var(--u)); border-radius:var(--r-pill); border:1px solid var(--border); background:var(--card); color:var(--body-2); font-size:calc(11.4*var(--u)); font-weight:500; line-height:1.4; display:flex; align-items:center; gap:calc(5.5*var(--u))
- `.card` — background:var(--card); border-radius:var(--r-card); box-shadow:var(--sh-card); padding:calc(14.7*var(--u)); position:relative
- `.card-top` — display:flex; align-items:flex-start; gap:calc(10*var(--u))
- `.sec-h` — display:flex; align-items:baseline; gap:calc(7*var(--u)); padding:calc(14*var(--u)) 0 calc(2*var(--u)); font-size:calc(12.4*var(--u)); font-weight:700; color:var(--ink)
- `.card-p` — white-space:nowrap; overflow:hidden; text-overflow:ellipsis; max-width:100%
- `.card-a` — white-space:nowrap; overflow:hidden; text-overflow:ellipsis
- `.chip` — white-space:nowrap
- `.card-cat` — font-size:calc(10.1*var(--u)); font-weight:500; color:var(--muted); margin-top:calc(2*var(--u)); padding-inline-start:calc(23.9*var(--u))
- `.tab` — width:calc(60.7*var(--u)); display:flex; flex-direction:column; align-items:center; gap:calc(4.2*var(--u)); color:var(--muted); font-size:calc(10.1*var(--u)); font-weight:500; line-height:1.4
- `.fab` — position:fixed; bottom:calc(45.1*var(--u)); left:calc(50% - 215px + 19.9*var(--u)); z-index:21; width:calc(53.7*var(--u)); height:calc(53.7*var(--u)); border-radius:50%; background:var(--navy); color:var(--on-navy); box-shadow:var(--sh-fab),0 0 0 calc(5.2*var(--u)) #FFFFFF; display:flex; align-items:center; justify-content:center
- `.sheet` — position:absolute; top:calc(93.6*var(--u)); bottom:0; left:50%; transform:translateX(-50%); width:100%; max-width:430px; background:var(--card); border-radius:var(--r-sheet) var(--r-sheet) 0 0; box-shadow:var(--sh-sheet); padding:calc(8.7*var(--u)) calc(21.7*var(--u)) 0; display:flex; flex-direction:column
- `.sh-h` — display:flex; align-items:center; gap:calc(6.9*var(--u)); padding:calc(1.7*var(--u)) 0 calc(5.2*var(--u)); flex:none
- `.sh-b` — flex:1; overflow-y:auto; overscroll-behavior:contain; padding-bottom:calc(10*var(--u)); position:relative
- `.sh-f` — display:flex; gap:calc(8.7*var(--u)); padding:calc(18.2*var(--u)) 0 calc(19.9*var(--u)); flex:none; background:var(--card)
- `.btn-pri` — flex:1; height:calc(58.5*var(--u)); border-radius:var(--r-pill); background:var(--navy); color:var(--on-navy); font-size:calc(14.9*var(--u)); font-weight:600; line-height:1; box-shadow:var(--sh-primary)
- `.btn-gh` — width:calc(76.3*var(--u)); height:calc(58.5*var(--u)); border-radius:var(--r-pill); background:var(--card); border:1px solid var(--border); color:var(--body-2); font-size:calc(14.6*var(--u)); font-weight:500; line-height:1
- `.btn-row` — height:calc(53.7*var(--u)); border-radius:var(--r-row); display:flex; align-items:center; justify-content:center; font-size:calc(13.5*var(--u)); font-weight:600; line-height:1; margin-bottom:calc(9.5*var(--u))
- `.inp` — display:flex; align-items:center; height:calc(49.4*var(--u)); padding:0 calc(14.7*var(--u)); gap:calc(8.7*var(--u)); background:var(--field); border:1px solid var(--field-border); border-radius:var(--r-input)
- `.rem-item` — display:flex; align-items:center; gap:calc(10*var(--u)); padding:calc(12.1*var(--u)) calc(14.7*var(--u)); background:var(--card); border:1px solid var(--field-border); border-radius:var(--r-input)
- `.comm-line` — display:flex; align-items:center; justify-content:space-between; gap:calc(8*var(--u)); background:var(--card); border:1px solid var(--field-border); border-radius:var(--r-input); padding:calc(11*var(--u)) calc(14*var(--u)); margin-bottom:calc(10*var(--u))
- `.cpay` — margin-top:calc(9*var(--u)); width:100%; border:none; border-radius:calc(12*var(--u)); padding:calc(10*var(--u)); font-family:inherit; font-size:calc(12.4*var(--u)); font-weight:800; background:var(--navy); color:#fff; cursor:pointer
- `.sec-tg` — width:100%; border:none; background:none; font-family:inherit; color:inherit; cursor:pointer; text-align:start; display:flex; align-items:center; justify-content:space-between; gap:calc(8*var(--u)); padding:calc(6*var(--u)) calc(2*var(--u))
- `.gh-slot` — position:relative; width:100%; max-width:390px; height:337px; margin:0 auto; overflow:hidden
- `.gh-bubble` — position:relative; z-index:2; margin:-4.62rem 1.06rem 0; background:var(--card); border-radius:1.15rem; padding:.7rem 1rem .82rem; box-shadow:0 .4rem 1.25rem rgba(31,41,51,.075)
- `.gh-card` — border-radius:1.15rem; padding:.6rem .95rem .68rem; font-size:.9rem; line-height:1.72; font-weight:500; white-space:pre-wrap; word-break:break-word; max-width:100%; overflow-wrap:anywhere
- `.gh-composer` — flex:none; display:flex; align-items:center; gap:.5rem; padding:.55rem .9rem calc(.55rem + 79.7*var(--u) + env(safe-area-inset-bottom,0px)); background:var(--bg); border-top:1px solid rgba(211,220,228,.7)

## 9. The one number to carry to Android

```
--u           0.0576923rem   (1u = 1px at 390 wide; every N in calc(N*var(--u)) is that many px at 390)
root font     clamp(15.6px, calc(100vw * 16 / 360), 19.1px)   = 17.33px at 390
```
