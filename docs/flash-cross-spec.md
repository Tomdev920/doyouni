# Ghost transition: flash-cross

Final technique for switching the Doyouni ghost between its neutral and happy states.
Chosen by the user. Everything below reproduces the reference render exactly.

## Files

| File | What it is | Frames | Duration |
|---|---|---|---|
| `21-flash-cross-FINAL.mp4` | Reference render, full sequence neutral to happy and back | 103 | 4.292 s |
| `flash-cross-bridge.mp4` | The transition alone, neutral to happy | 9 | 0.375 s |
| `flash-cross-bridge-reverse.mp4` | The transition alone, happy to neutral | 9 | 0.375 s |

All three are 640x640, 24 fps, H.264 High, yuv420p, CRF 12, no audio.

The two bridge clips are the drop-in assets. The reference render exists to show the
effect in context and to compare against in review.

## What the effect is

Three things happen at once over 375 ms:

1. The outgoing clip freezes on one frame (A).
2. The incoming clip is held on one frame (B), and the picture dissolves from A to B.
3. A white overlay flashes to 80% at the midpoint and falls off.

Both sides are stills, so no two moving clips are ever on screen together. That is
what removes the double face. The flash then hides the dissolve itself.

## Numbers

24 fps, so one frame is 41.667 ms. The window is 9 frames, centred on the swap.

`t` is milliseconds from the swap instant, which is the middle of the window.

- **Dissolve**: `p = smoothstep(u)` where `u = clamp((t + 166.67) / 333.33, 0, 1)`
  and `smoothstep(u) = u*u*(3 - 2*u)`
- **Flash**: `alpha = 0.80 * exp(-(t / 70.83)^2)` over white `#FFFFFF`

| frame | t (ms) | dissolve p | flash alpha |
|---|---|---|---|
| 0 | -166.67 | 0.000 | 0.003 |
| 1 | -125.00 | 0.043 | 0.036 |
| 2 | -83.33 | 0.156 | 0.200 |
| 3 | -41.67 | 0.316 | 0.566 |
| 4 | 0.00 | 0.500 | 0.800 |
| 5 | +41.67 | 0.684 | 0.566 |
| 6 | +83.33 | 0.844 | 0.200 |
| 7 | +125.00 | 0.957 | 0.036 |
| 8 | +166.67 | 1.000 | 0.003 |

Composite order: `out = lerp(A, B, p)`, then `out = lerp(out, white, alpha)`.

## Which frames

The neutral clip blinks once per loop. Its eyes are shut on frames 33 and 34
(shown at 1.3333 s and 1.3750 s). The happy clip is happy from its first frame, so
frame 58 (2.3750 s) was chosen only because its body height matches neutral frame 33.

- neutral to happy: A = neutral frame 33 (seek 1.3333 s), B = happy frame 58 (seek 2.3750 s)
- happy to neutral: A = happy frame 82 (seek 3.3750 s), B = neutral frame 34 (seek 1.3750 s)

After the bridge ends, play the incoming clip from the frame after B:

- neutral to happy: play happy from frame 59 (2.4167 s)
- happy to neutral: play neutral from frame 35 (1.4167 s)

Entering the bridge on the blink is safe with some slack: frames 33 and 34 are both
eyes-shut and differ by 0.71 (mean absolute pixel difference out of 255), so a
trigger anywhere inside 1.3333 s to 1.4167 s lands invisibly.

## Web page

Bridge mode, no per-frame maths, one extra video element:

```html
<div class="ghost" style="position:relative;width:160px;height:160px;overflow:hidden">
  <video id="gA" src="/media/ghost-neutral.mp4" muted playsinline autoplay loop
         style="position:absolute;inset:0;width:100%;height:100%"></video>
  <video id="gB" src="/media/ghost-happy.mp4" muted playsinline
         style="position:absolute;inset:0;width:100%;height:100%;opacity:0"></video>
  <video id="bridge" src="/media/flash-cross-bridge.mp4" muted playsinline preload="auto"
         style="position:absolute;inset:0;width:100%;height:100%;display:none"></video>
</div>
```

```js
const NEUTRAL_BLINK = 1.3333, HAPPY_START = 2.4167;

async function toHappy() {
  // wait for the neutral blink, then hand over
  while (gA.currentTime < NEUTRAL_BLINK || gA.currentTime > NEUTRAL_BLINK + 0.0833) {
    await new Promise(r => requestAnimationFrame(r));
  }
  gA.pause();
  bridge.style.display = 'block';
  bridge.currentTime = 0;
  bridge.play();
}

bridge.addEventListener('ended', () => {
  bridge.style.display = 'none';
  gB.currentTime = HAPPY_START;
  gB.style.opacity = 1;
  gB.play();
  gA.style.opacity = 0;
});
```

Runtime mode, if you would rather not ship the bridge file:

```js
const W = 375, HALF = 166.67;
function flashAlpha(t) { return 0.80 * Math.exp(-Math.pow(t / 70.83, 2)); }
function dissolve(t) {
  const u = Math.min(1, Math.max(0, (t + HALF) / (W - 41.667)));
  return u * u * (3 - 2 * u);
}

async function toHappyRuntime() {
  gA.pause();
  gB.currentTime = 2.375;                       // happy frame 58
  await new Promise(r => gB.addEventListener('seeked', r, { once: true }));
  gB.pause();
  const t0 = performance.now();
  (function step(now) {
    const t = now - t0 - HALF;
    gB.style.opacity = dissolve(t);
    flash.style.opacity = flashAlpha(t);
    if (now - t0 < W) requestAnimationFrame(step);
    else { flash.style.opacity = 0; gB.style.opacity = 1; gA.style.opacity = 0;
           gB.currentTime = 2.4167; gB.play(); }
  })(t0);
}
```

## Compose

```kotlin
private const val FPS_MS      = 41.667f
private const val WINDOW_MS   = 375f
private const val HALF_MS     = 166.67f
private const val FLASH_PEAK  = 0.80f
private const val FLASH_SIGMA = 70.83f

fun flashAlpha(t: Float): Float = FLASH_PEAK * exp(-((t / FLASH_SIGMA) * (t / FLASH_SIGMA)))

fun dissolve(t: Float): Float {
    val u = ((t + HALF_MS) / (WINDOW_MS - FPS_MS)).coerceIn(0f, 1f)
    return u * u * (3f - 2f * u)
}
```

Bridge mode with ExoPlayer, which is the simplest thing to ship:

```kotlin
val bridge = remember { ExoPlayer.Builder(ctx).build().apply {
    setMediaItem(MediaItem.fromUri("asset:///flash-cross-bridge.mp4"))
    repeatMode = Player.REPEAT_MODE_OFF
    prepare()
} }
```

Runtime mode, no bridge asset:

```kotlin
val progress = remember { Animatable(0f) }
LaunchedEffect(Unit) {
    progress.animateTo(1f, tween(375, easing = LinearEasing))
}
val t = progress.value * WINDOW_MS - HALF_MS
Box(Modifier.size(160.dp)) {
    Image(neutralFrame, null, Modifier.fillMaxSize().alpha(1f - dissolve(t)))
    Image(happyFrame,    null, Modifier.fillMaxSize().alpha(dissolve(t)))
    Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = flashAlpha(t))))
}
```

Both platforms must use the same three constants or they will drift: window 375 ms,
flash peak 0.80, sigma 70.83 ms.

## If the change cannot wait for the blink

The reference is built on the neutral blink. If a state change has to fire the moment
it is requested, the same curve runs from whatever frame the outgoing clip is on. It
still works, because both sides are held stills, but if the outgoing frame has the
eyes open there is one frame (42 ms, at 57% flash) where a faint second set of eyes
is visible. Measured: freezing on neutral frame 47 instead of 33 raises the
outgoing-to-incoming pixel difference from 5.29 to 7.38.

A fix that removes that frame, if it is ever wanted: shorten the dissolve from 9
frames to 3 so the blend only exists at the flash peak. That changes the approved
look, so it needs its own sign-off.

## What not to do

- Do not cross-fade two playing clips. That is what produced the double face.
- Do not hold the incoming clip past frame 58/34 before dissolving. The hold is only
  ever one frame, the incoming frame itself.
- Do not raise the flash above 0.80. It washes the ghost out completely at the peak.

## Limits

Frame numbers belong to these two clips. If the ghost is re-rendered, re-derive the
blink frame in the neutral clip and the matching body frame in the happy clip, then
re-render the bridge.
