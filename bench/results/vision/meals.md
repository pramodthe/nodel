# Meal photos with LFM3-VL-2B on the phone

`VisionBench` (`--es spike vision`): seven food photos from Wikimedia Commons (public domain or freely licensed, not in
the repository; push them to `files/vision/` as `food-<name>.jpg`) and two pictures drawn on the phone that are not food
(a shop receipt and a blank wall). LFM3-VL-2B (Q8_0, its image part on the CPU) reads each one with the meal prompt and
the `FoodAnalysis` grammar, with LFM3 loaded beside it as when Nodel is open. A dish counts as named when a word of the
photo's name (or a synonym: porridge for oatmeal, pasta for spaghetti) is in the dish or its items. Calories are logged,
not scored: a stock photo has no right number. realme GT 7 Pro, 7 December 2026.

| Run | Prompt | Dishes named | Not food called food | Failed | Per photo, p50 (engine warm) | First photo, with the engine start |
|---|---|---|---|---|---|---|
| 1 | `food.v1`: "This is a photo of a meal…", 600 tokens | 6/7 | 2/2 | 1 (sushi: the answer ran out of tokens) | 11.2 s | 16.9 s |
| 2 | `food.v2`: decide first whether it is food; at most 8 items; 1,000 tokens | **7/7** | 1/2 (the blank wall, as pasta) | 0 | 23.5 s (see below) | 16.7 s |
| 3 (7 Dec, morning) | `food.v2`, the same | 7/7 | 1/2 (the wall) | 0 | **13.3 s** | 15.8 s |

- `food.v1` told the model the photo was a meal, and it found one in a receipt ("Corner shop meal", 142 kcal) and a
  blank wall. `food.v2` asks first; the receipt is now "not food", the wall still isn't. In the app a photo reaches this
  step only when ML Kit's labels sort it as a meal or the user logs it as one.
- Run 2's answers were longer than run 1's (the sushi platter listed more than 8 items). It was also slow for another
  reason: from the third photo on, the engine wrote about 13.6 tokens a second instead of 26, a sudden halving that
  stayed. Run 3 gave the same answers token for token, at about 26 tokens a second throughout, with nothing else loaded
  but LFM3; so in run 2 something else on the phone, most likely Nodel's own background work on the NPU, was sharing
  it (its logs are gone, so this is not proven). The engine reads the photo and prompt (about 1,000 tokens) in 2–5 s.
  LFM Lab measured the same model at 24.8 tokens a second.
- The estimates are plausible but rough (a whole margherita pizza at 450–700 kcal); each comes with a range, and code
  checks that the items, the macros and the total agree before the user sees it.

Raw output: [`meals-run1.txt`](meals-run1.txt), [`meals-run2.txt`](meals-run2.txt), [`meals-run3.txt`](meals-run3.txt).
