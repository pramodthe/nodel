# Kept mascot: app assets

The little robot astronaut (mascot version XI), rendered for the app. Everything here was made
from one 3D file, through one fixed camera, so any picture can replace any other without the
mascot jumping or changing size.

## What is in this folder

| Folder | What | Size |
|---|---|---|
| `png/` | 18 still expressions, transparent background, 736 x 896. `mascot_avatar.png` is the head only, 512 x 512, for chat avatars and small logos. | 9.7 MB |
| `webp/` | 29 animations, **transparent background**, 368 x 448. Use these in the app. | 8.2 MB |
| `gif_black/` | The same 29 animations as GIFs on solid black. | 13.3 MB |
| `gif_white/` | The same 29 animations as GIFs on solid white. | 12.9 MB |
| `site/mascot.webp` | Transparent, 512 x 492: the same size as the website's current `assets/mascot.webp`, so it drops in. | |
| `preview/` | An expression sheet and two demo GIFs. For looking at, not for shipping. | |

File names are already valid Android resource names (`mascot_...`, lower case, underscores).
`webp/`, `gif_black/` and `gif_white/` use the same names on purpose: copy **one** of them into the app.

**Which format:** animated WebP for the app. It keeps the transparent background and full colour,
so it works on the black screen and on any other. GIF has no soft transparency and only 256
colours; use the GIFs where GIF is the only option (a README, a chat message).

## Talking frames

`talk/` holds five stills for a mouth that moves with Nodel's voice: `mascot_talk_0` (closed), `_1`, `_2`, `_3`
(more and more open) and `_o` (an "o"). They were rendered from `Mascot XI.blend` with its build script's own camera
and framing (`export` setup, 368 x 448, transparent): the rest pose and neutral face, with only the mouth's shape keys
changed (`Open` 0.3, 0.6, 0.95; `O` 0.7), so switching between them and the animations never moves the mascot. The app
has them as `drawable-nodpi/mascot_talk_*.webp` (`live/MascotStage`). `mascot_look_ring` is the same pose with the
eyes up and to the viewer's left (gaze -0.8, 0.6; brows up 0.35), for voice mode's camera ring above and left of it.

## Extra moves

`moves/` holds six more animations made for voice mode, in the same style and through the same camera:
`nod` (1.3 s, "yes" or "got it"), `shake` (1.5 s, a head shake for "I don't have that"), `shrug` (1.8 s, "I didn't
catch that"), `bow` (2.0 s, "thank you"), `spin` (1.7 s, a hop and a full turn) and `dance` (3.2 s, bouncing on the
beat with the arms pumping in turn). Each starts and ends at rest. `render_moves.py` defines them with the build
script's own helpers and renders them in Blender (on a copy of `Mascot XI.blend`); `encode_moves.sh` makes the
WebPs and warns when a frame leaves the picture. The app has them as `drawable-nodpi/mascot_anim_<name>.webp`.

## The animations

All animations run at 80 ms a frame (12.5 frames a second).

| File | Length | Starts and ends | Meant for |
|---|---|---|---|
| `mascot_anim_idle` | 2.9 s | loops seamlessly | the default: breathing, one blink |
| `mascot_anim_look` | 3.1 s | at rest | looking left, right, up, down |
| `mascot_anim_wave` | 3.5 s | at rest | hello: first open, greeting |
| `mascot_anim_giggle` | 1.6 s | at rest | small success, something nice |
| `mascot_anim_cheer` | 2.0 s | at rest | big success: a jump with arms wide |
| `mascot_anim_think` | 3.0 s | at rest | working on an answer (hand to chin, eyes narrowed) |
| `mascot_anim_listen` | 0.8 s | **ends in the pose and stays** | microphone on: leans in, eyes wide |
| `mascot_anim_squeeze` | 0.7 s | **ends in the pose and stays** | long-press on the mascot |
| `mascot_anim_swipe` | 1.4 s | at rest | pushed sideways by a swipe |
| `mascot_anim_lean` | 2.6 s | at rest | sways left and right (for tilt, or just play it) |
| `mascot_anim_dizzy` | 2.4 s | at rest | error, confusion |
| `mascot_anim_sleep` | 3.9 s | at rest | nothing has happened for a while |
| `mascot_anim_face_<name>` | 1.1 s | neutral face | a quick reaction; body stays still |

Faces: `blink`, `happy`, `laugh`, `wink`, `surprised`, `listening`, `thinking`, `squeeze`,
`dizzy`, `sleepy`, `asleep`, `sad`, `angry`, `look_left`, `look_right`, `look_up`, `look_down`.
Each has a matching still in `png/` (plus `mascot_neutral.png`).

The usual pattern: loop `idle`; when something happens, play one clip once, then go back to `idle`.
Every clip except `listen` and `squeeze` begins and ends in the rest pose, so the switch is invisible.
For `listen` and `squeeze`, play once, leave it on its last frame while the state lasts, then go back to `idle`.

## Using them in the app (Android, Jetpack Compose)

I could not see the app's code when writing this, so this is the general way to do it, not a
patch for your files. It uses only Android's own classes (API 28+; Kept needs Android 12).

1. Copy `png/*.png` and `webp/*.webp` into `app/src/main/res/drawable-nodpi/`.
2. A still picture:

```kotlin
Image(
    painter = painterResource(R.drawable.mascot_neutral),
    contentDescription = "Kept",
    modifier = Modifier.size(184.dp, 224.dp),      // keep the 368:448 shape
)
```

3. An animation:

```kotlin
// android.graphics.ImageDecoder
// android.graphics.drawable.{Animatable2, AnimatedImageDrawable, Drawable}
// android.widget.ImageView
// androidx.compose.ui.viewinterop.AndroidView

@Composable
fun Mascot(
    @DrawableRes clip: Int,
    modifier: Modifier = Modifier,
    loop: Boolean = true,
    onFinished: () -> Unit = {},
) {
    val resources = LocalContext.current.resources
    val drawable = remember(clip) {
        ImageDecoder.decodeDrawable(ImageDecoder.createSource(resources, clip))
    }
    val finished by rememberUpdatedState(onFinished)

    DisposableEffect(drawable, loop) {
        val animated = drawable as? AnimatedImageDrawable
        val callback = object : Animatable2.AnimationCallback() {
            override fun onAnimationEnd(d: Drawable?) = finished()
        }
        animated?.repeatCount = if (loop) AnimatedImageDrawable.REPEAT_INFINITE else 0
        animated?.registerAnimationCallback(callback)
        animated?.start()
        onDispose {
            animated?.unregisterAnimationCallback(callback)
            animated?.stop()
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.FIT_CENTER } },
        update = { it.setImageDrawable(drawable) },
    )
}
```

4. Idle by default, one clip on an event, then back:

```kotlin
var clip by remember { mutableIntStateOf(R.drawable.mascot_anim_idle) }

Mascot(
    clip = clip,
    loop = clip == R.drawable.mascot_anim_idle,
    onFinished = { clip = R.drawable.mascot_anim_idle },
    modifier = Modifier.size(184.dp, 224.dp),
)

// somewhere in your event handling:
// clip = R.drawable.mascot_anim_wave      // greeting
// clip = R.drawable.mascot_anim_think     // while an answer is being worked out
// clip = R.drawable.mascot_anim_cheer     // done
```

For `listen` and `squeeze`, do not switch back in `onFinished`; switch back when the microphone
closes or the finger lifts.

If the app already loads images with Coil, its animated-image decoder plays these files too
(`ImageDecoderDecoder` in Coil 2, `AnimatedImageDecoder` in Coil 3, both in the `coil-gif` add-on).
Check the Coil documentation for the version you use.

## On the black screen

Nothing on the mascot is black any more: joints, hips and thighs are Kept blue `#2F5BEA`, and the
hands are the same sky blue as the shoes. Use the transparent WebPs or PNGs straight on the black
background. On a white or very light background the white shell has little contrast at its edge;
put it on the lavender canvas or a soft shadow there.

## On the website

Replace `assets/mascot.webp` with `site/mascot.webp` (same 512 x 492 size) and change the alt text
from "a friendly blue creature" to something like "Kept's mascot, a small robot astronaut".
For a moving hero image, `preview/demo_white.gif` or any file from `webp/` works in an `<img>` tag.

## What to ship

Only what the app uses. The 12 movement WebPs are about 7.1 MB together and the 17 face
WebPs about 1.1 MB; the stills are large (736 x 896) and can be scaled down if you only show
them small. The GIF folders and `preview/` do not need to go into the app.

## Making changes

The source is `~/Desktop/mascot/Mascot XI.blend` with `Mascot XI - build script.py` next to it.
In Blender, `export_frames(folder)` and `export_stills(folder)` from that script render the
transparent frames and stills again; the single frames behind these animations are in
`~/Desktop/mascot/Mascot XI assets/frames/`.
