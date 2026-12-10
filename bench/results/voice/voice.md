# Reading documents and writing down voice with LFM3-Omni-2B

On 7 December 2026, LFM3-Omni-2B replaced Google's ML Kit text recognition (photos and PDF pages) and Android's
speech recognizer (voice notes, speaking to Ask). Measured on a realme GT 7 Pro, with the model's language part on the
NPU and its image and audio part on the CPU.

## First, in LFM Lab's server: 4-bit or 8-bit?

[`omni_probe.py`](omni_probe.py) sent B16's eight documents (first page of each PDF, at 1,024 px) and six voice clips
to llama.cpp's server on the phone, started with LFM Lab's `tools/lab-server.sh live omni` (4-bit) and `live omni-q8`.
Each answer was scored against the true text: word error rate (WER: words missed, added or wrong, over the words in the
true text) and whether every amount, date, time and code survived. ML Kit's text for the same documents, taken from
Nodel's database, was scored the same way.

| | Documents: WER / amounts, dates, times, codes kept / per page | Voice: WER / per 5-second clip | Writing speed |
|---|---|---|---|
| LFM3-Omni 4-bit (Q4_0) | **0.000** / **50/50** / 5.5 s | 0.18 / 0.8 s | 44 tokens a second |
| LFM3-Omni 8-bit (Q8_0) | 0.000 / 50/50 / 6.5 s | 0.20 / 1.2 s | 27 tokens a second |
| ML Kit (what Nodel had) | 0.110 / 50/50 / — | — | — |

ML Kit's errors were mostly order: it read a receipt's prices as a column after the word TOTAL. LFM3-Omni kept each
price on its item's line. The voice WER here counts "7" against "seven" as a mistake; most of it is that. 4-bit was as
accurate and faster, so Nodel uses it (1.0 GB, plus 0.5 GB for the image and audio part).

## Then, inside Nodel

| Test | Result | Raw output |
|---|---|---|
| B16 documents, read by LFM3-Omni and sorted by the pipeline | types 8/8, appointments 2/2, totals 4/4, retrieval top-1 11/12, top-3 12/12, held-out 6/6 (the same as with ML Kit); all 8 sorted in 84 s (25–36 s with ML Kit) | [`b16-omni-run1.txt`](../documents/b16-omni-run1.txt) |
| Voice (`--es spike voice`): 6 clips through Nodel's voice-note path | real mistakes 7% of words (numbers as digits and British/American spellings not counted); 0.7–0.8 s for 5–6 s of speech, 1.8 s for 14 s; the engine loads in 2.2 s | [`omni-run1.txt`](omni-run1.txt) |
| The same 6 clips again, after LFM3-Omni and LFM3-VL were given one engine base (`MediaModel`) | unchanged: 7%, median 0.8 s | [`omni-run2.txt`](omni-run2.txt) |
| Room noise (7 Dec): two 3-second clips with no words, a machine hum and plain hiss, next to the 6 speech clips | before: Live turned the room's hum into "The hum of machinery fills the air." and sent it to Ask; now the listening prompt asks for "(no speech)" and both clips come back empty (0.3 s). The speech clips: real mistakes 9% (7% before; "I went to the gym at seven" lost "at seven"), median 0.77 s | [`omni-run3-noise.txt`](omni-run3-noise.txt) |
| Plain speech recognition (10 Dec): "Perform ASR." and the audio alone, a short text checked once more for noise, because told to write the words down the model did what spoken requests said ([verbatim](verbatim.md)) | real mistakes 4.0% (6.1% in run 4, the same 9 clips); "at seven" kept; "ends in 3-9" (was "039"), "Argus" (was "Argos"); no words from the noise | [`omni-run6-asr.txt`](omni-run6-asr.txt) |
| Speaking (`--es spike speak`): one sentence through `/tts`, as Live mode does | first sound after 116 ms; 6.4 s of speech made as fast as it plays | — |

The voice clips: five sentences spoken by macOS voices (`say`, British and American, 4.5–6.3 s) and one recorded
14-second note from the repository's test assets. Synthetic speech is clearer than a person in a street; treat these as
a best case.

**What it gets wrong:** names it hasn't heard and spoken digits. "Fernhill" was written "furnal", "Priya's" became
"This", and "ends in two three nine" became "ends in 039". In the lab run, "Ditchling" was "Dishing" and "Argos" once
"Argus".

**Meal photos stay with LFM3-VL.** LFM3-Omni also looked at the seven meal photos: at 4-bit it named all seven once its
list of items was capped at eight, but took both non-food pictures for food (a receipt as "Breakfast") and its calories
were far off (a sushi platter at 120 kcal, porridge at 780); 8-bit was no better and slower. See
[`../vision/meals.md`](../vision/meals.md).

**Not measured yet:** a real lab report or prescription photo read by LFM3-Omni (the lab-report reader expects table
rows joined with " | ", which the reading prompt asks for), long voice notes (over 30 seconds they are sent in pieces cut
at a pause), and real speech in noise.
