# Live's voice came in chunks: the speech engine's threads

On 9 December Live's spoken replies came in chunks with pauses ("holding and breaking"), and took 22–60 s to make a few
seconds of speech. Live's built-in test (`--es spike live`) was fast at the same time. realme GT 7 Pro (8 cores).

## The cause

LFM3-Omni makes speech on the CPU (its image and audio part, `--mmproj-device none`), and its engine started without a
thread count, so llama.cpp ran one thread per core: 8. Its threads wait for each other at every step, so one core
busy with anything else stalls all of them. The real Live screen keeps Nodel's main process at 70–90% of a core
(the visor, the microphone's level, the camera preview); the built-in test doesn't show it. Keeping one core busy with
a loop (`yes > /dev/null`) made the built-in test as slow as the real screen:

| Speech | 8 threads, cores free | 8 threads, one core busy |
|---|---|---|
| 4.3–4.5 s | 5.7 s | **110 s** |
| 1.4 s | 1.6 s | **39 s** |
| 2.3–2.6 s | 2.8 s | **56 s** |

(While a reply is made the engine uses 400–700% CPU. Do Not Disturb was also on that evening and muted every reply,
`zen mode restricted pkg=app.nodel … muted`; that was the phone's setting, not Nodel.)

## The fix

`MediaModel` starts Omni's and VL's engine with the cores less two (`-t 6 -tb 6` here):

| Speech | 6 threads, cores free | one core busy | two cores busy |
|---|---|---|---|
| 4.3–4.5 s | 4.6 s | 3.8 s | 4.3 s |
| 1.4 s | 1.4 s | 1.4 s | 1.4 s |
| 2.2–2.6 s | 2.2 s | 2.4 s | 2.2 s |

A reply is now made as fast as it plays (the time includes waiting for the speaker), and writing down what was said is
unchanged (250–560 ms a sentence, as with 8). Raw: [`threads/`](threads/).

## Limits

- Measured with the built-in test and a busy loop standing in for the Live screen; the real screen was checked by the
  user afterwards.
- The LLM, d1 and embedding engines run on the NPU and weren't changed.
