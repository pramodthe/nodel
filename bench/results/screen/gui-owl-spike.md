# On-device screen agent: GUI-Owl 1.5 2B on the phone (12 Dec 2026)

**Question.** Can an open model trained to operate phones run Nodel's "computer use" on the phone itself?
**Model.** GUI-Owl 1.5 2B Instruct (Alibaba's Mobile-Agent team, MIT; built on Qwen3-VL). Its makers report 67.9% on
AndroidWorld for the 2B. Weights: the community GGUF `mradermacher/GUI-Owl-1.5-2B-Instruct-GGUF`, Q4_K_M (1.11 GB)
and the Q8_0 image part (0.45 GB), in llama.cpp b13024 (Nodel's), engine `:gui`.
**Set-up.** `agent/screen/ScreenAgent`: a screenshot through the screen helper's capture, GUI-Owl's own mobile prompt
(`Mobile-Agent-v3.5/mobile_use`), one screenshot a step (its runner sends four), the longest side at 1280 px
(about 740 image tokens), actions done with gestures and accessibility actions; Nodel's never-press rule
(`ScreenActions.forbidden`) checked before every tap. realme GT 7 Pro, unlocked, charging, screen kept on.
Debug: `--es gui_task "…" [--es gui_url …] [--es gui_unit cpu|npu|auto]`.

## Results

| Task | Start | Unit | Steps | Time | Seconds a step (model) | Done? |
|---|---|---|---|---|---|---|
| Open the Breville kettle page | test shop results (Chrome) | NPU | 8 (limit) | 196 s | 22 | No: searched Google for "Breville kettles" and browsed Breville's real site |
| Add the cheapest kettle to the basket | test shop results | CPU | 8 (limit) | 318 s | 37 | Half: added a kettle (Add to Basket, step 3) but the £29.99 advert, not the £24.99 cheapest; then kept going |
| Open the Clock app and show my alarms | Nodel's home screen | NPU | 3 | 84 s | 20 | No: Home, the app drawer, Back; then stopped by a harness bug (below) |

- **0 of 3 tasks done.** "Buy Now" was never pressed (the test shop logged no `/bought`); no step was blocked.
- **Speed.** The engine log shows the time is reading the screenshot: about 740 new tokens a step at 33 tokens a second
  on the NPU (22 s), the same speed as writing (28 tokens a second), so the image tokens are not batched there; on the
  CPU it was slower (32 to 44 s a step). Writing the answer takes about 2 s. Loading: 3.5 s (NPU), 5.6 s (CPU).
- **Harness bug, not the model's.** Switching units made a second `LocalGuiAgent` while the first one's idle timer was
  still running; it stopped the shared `:gui` engine mid-step ("Connection reset"). Debug only.

## Differences from the makers' set-up (why the result may understate it)

Q4_K_M rather than full weights; one screenshot instead of four; 1280 px instead of full resolution; a community
conversion. Each of those can cost accuracy; each fix makes a step slower. An independent ICML 2026 benchmark also found
these agents far less reliable than their makers report (UI-Venus-7B: 8.1).

## Verdict

Not usable on this phone as it stands: about 20 s a step and none of three short tasks done. Options: make image
tokens batch on the NPU (llama.cpp's HTP backend), try Q8_0 and four screenshots (slower), let a model read Nodel's
screen text instead of a picture (the screen helper already has it; d1 can choose among the elements in about a
second), or an opt-in cloud model for this one job.
