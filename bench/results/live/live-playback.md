# Live's voice: a speaker buffer for the whole reply, and a cheaper camera preview

After the thread fix ([`live-threads.md`](live-threads.md)) Live's replies were "better than before" but still came with
breaks on the real Live screen. Live's built-in test (`--es spike live`) was smooth, so this time the real screen was
measured: Live opened from Ask's visor, the camera on as Live starts it, and questions spoken from a laptop's speaker
next to the phone. realme GT 7 Pro, 10 December 2026. Each reply logs how long its speech took to make, how long it
played, and how many times the speaker ran out of sound (`AudioTrack.underrunCount`).

## Two causes

**The speaker's buffer held 0.48 s.** Live wrote each piece of speech into it as it was made, and a write waits while
the buffer is full, so the model made speech only as fast as it played. The next sentence was started only when the
last had nearly played, and any slow moment left the speaker with nothing to play.

**The camera takes about a core.** With Live's camera on (CameraX preview, by default 30 frames a second at the camera's
largest preview), the phone's camera service (`vendor.qti.camera.provider-service_64`) used 55–113% of a core all the
time, and Nodel's own process 35–96% (27–72% with the camera off). The speech engine's six threads then ran at
300–400% instead of 600%, and on the real screen speech was made at 0.8–1.4 times its playing time, against 0.55–0.65 in
the built-in test, which has no camera.

## The change

- `LiveSession.speak`: the speaker's buffer holds 30 s, so the model makes speech as fast as it can; playing starts once
  0.5 s is waiting (`setStartThresholdInFrames`), and the threshold drops to one frame when the reply is all made, so a
  short reply plays too.
- `LiveCamera`: the preview asks for 15 frames a second at about 960 × 720 (the phone gave 720 × 540); the camera
  service then used 34–69% of a core. A picture for a question about what the camera sees is taken from the same
  preview, now smaller.

## Results

Speech made, as a share of its playing time (under 1: faster than it plays), and how often the speaker ran dry.

| Real Live screen | Replies (s of speech) | Made in | Ran dry |
|---|---|---|---|
| Old playback, camera at its default | 25.2 | 1.06 | **7 times** (about 0.9 s of gaps) |
| New playback, camera at its default | 4.0, 2.2, 4.2, 20.2 | 0.80, 1.00, **1.40**, 0.86 | once (1.75 s, in the 4.2 s reply) |
| New playback, camera 15 fps 720 × 540 | 2.2, 2.2, 2.2, 2.4 | 0.97, 0.97, 0.90, 0.83 | never |
| New playback, camera off | 23.4, 3.8, 1.1 | 0.69, 0.70, 0.74 | never |

| Built-in test (no camera, one core busy) | Replies | Made in | Ran dry |
|---|---|---|---|
| Old playback | 7 | at the speaker's pace (the writes waited) | never |
| New playback | 7 | 0.55–0.65 (a 1 s reply 1.3: its start takes most of it) | never |
| Final build | 7 | 0.62–0.84 | never |

The first sound now comes about 0.3–0.5 s after the first piece of speech is made (the 0.5 s waiting, made faster than
it plays), as the old 0.48 s buffer also waited to fill. Raw: [`playback/`](playback/) (timings only, no words; the
`-cpu` files sample `top` every 2 s).

## Limits

- Few replies per row, in one room; the rows ran one after another as the phone warmed (battery 35 → 40.5 °C; the
  15 fps row was the warmest). The old and new real-screen rows had different replies.
- With the camera on, even at 15 fps, speech is made at 0.83–0.97 of its playing time: no gaps in these four replies,
  but little to spare, so a slow moment can still leave one. With the camera off it is 0.7.
- Live heard people talking nearby, in another language, and answered them as questions: it answers any voice the
  microphone hears.
