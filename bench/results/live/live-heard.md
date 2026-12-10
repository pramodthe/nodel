# Live leaves speech that isn't English unanswered

On 10 December Live answered people talking nearby in other languages: LFM3-Omni wrote their speech down as made-up
words in Latin letters, Nodel took each as a question ("I couldn't find that in your notes"), one took 20 s to answer.
Live's only checks were "no words" and "only filler words". realme GT 7 Pro, 10 December 2026.

## The sets

Written before any change (`testdata/maya/live_heard.jsonl`, 28 clips; `live_heard_heldout.jsonl`, 22): English
questions, requests and statements said by macOS voices with US, British, Indian, Australian, Irish and South African
accents (answered), and everyday sentences in 17 other languages (Hindi, Tamil, Kannada, Telugu, Bengali, Spanish,
French, German, Japanese, Chinese, Russian, Turkish; held out: Hindi, Tamil, Telugu, Bengali, Spanish, Italian,
Portuguese, Korean, Dutch, Indonesian), to be left alone. No recording of real people: the clips are made by
`bench/live/make_heard_clips.py` with `say`. `--es spike live-heard` writes each down with LFM3-Omni as Live does and
asks Live's check; nothing is answered, so nothing goes into Ask or memory.

## What LFM3-Omni writes for other languages

- Tamil, Kannada, Telugu, Bengali, Turkish, held-out Hindi: made-up words in Latin letters ("Indrumale nangal
  sinimagukku oggalama"), as on the day.
- Spanish, French, German, Italian, Portuguese, Indonesian: the language itself.
- Hindi (dev), Chinese, Russian, Korean: their own script. Live already left these alone, by accident: its filler check
  reads only a–z words, so a text with none counted as filler.
- Japanese came back translated ("Tomorrow morning, let's meet at the station."), Dutch half translated ("Bigman
  telephone, can you me even call?").

## The change

`live/LiveHeard`: after Live's own checks (no words; no word in English letters, now said outright; only filler), a
turn of two words or more is asked of d1, "Is this text written in English?", and left unanswered below 0.5. A single
word goes on as before ("Pue", a misheard question, gets "Sorry, I didn't catch that"); when d1 can't answer, the turn
is answered. The check applies after Nodel's own question too: "Yes" still passes as English.

d1 was screened with two questions on the development set: "Is this text written in English?" gave the English turns of two words or more
0.71–0.99 (0.92 or more but for "I had porridge fold breakfast") and the other languages 0.02–0.14; "Is this an
English sentence someone said to a phone assistant…?" gave "Thank you. That's all." 0.16 and "I had porridge…" 0.30,
so it wasn't used ([`heard/dev-d1.jsonl`](heard/dev-d1.jsonl)).

## Results

| | English answered | Other languages left alone |
|---|---|---|
| Development, before | 16/16 | 3/12 (the three in their own script) |
| Development, after | **16/16** | **11/12** (not Japanese, translated) |
| Held-out, old rules on the same transcripts | 12/12 | 1/10 |
| Held-out, after (run once) | **12/12** | **9/10** (not Dutch, half translated) |
| Live's own clips (`live-heard-live`) | 7/7 | "Yes. Yes. So", "Um, okay": 2/2, as before |

The check takes about 50 ms (d1's first load in a session, about 3.5 s, came first here; Ask's router loads d1 for the
same turn anyway). Raw: [`heard/`](heard/).

## Limits

- Speech LFM3-Omni translates or half-translates as it writes it down is answered (Japanese, Dutch here). Since speech
  is sent as plain speech recognition ([`../voice/verbatim.md`](../voice/verbatim.md), 10 December), both are written
  in their own language and left alone: development 12/12, held out 10/10, English still 16/16 and 12/12
  ([`heard/dev-asr.jsonl`](heard/dev-asr.jsonl), [`heard/heldout-asr.jsonl`](heard/heldout-asr.jsonl)).
- English said by someone else in the room is answered: telling voices apart would take a speaker check or a loudness
  rule, not tried.
- Seen along the way: LFM3-Omni sometimes did what a clip says instead of writing it down ("Write a haiku about the
  sea" came back as a haiku, "Waves whisper soft lullaby"), once put Nodel's system prompt into a transcript ("Nodel's
  language model. Gem's birthday is…"), and wrote "What's the capital of Peru?" in an Indian English voice as "Pue".
  The first two are fixed ([`../voice/verbatim.md`](../voice/verbatim.md)).
