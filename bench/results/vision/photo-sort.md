# Sorting a photo: d1 replaces ML Kit's image labels

A photo taken in Ask is sorted on the phone before anything else: a meal goes to the health log (LFM3-VL reads it), a
document or anything else is kept as a note (LFM3-Omni reads its text later). This was the last job of a Google model,
ML Kit's bundled image labeller: a meal if a food label ("Food", "Pizza"…) came back at 0.6 or more, else not.

d1-2B, Nodel's decision model, reads pictures with its image part (`mmproj-d1-2B-Q8_0.gguf`, 203 MB, on the CPU). It
answers one choice question, "What does this photo mainly show?", with a probability for each of meal, document and
other, in one pass (`PhotoSortBench`, `--es spike photo-sort`; `capture/PhotoModel` holds the question). realme GT 7
Pro, 7 December 2026.

**Photos** (24, pushed to `files/photo-sort/`, not in the repository): the 7 meal photos of the meal benchmark
(Wikimedia Commons), Maya's 8 document images and the Live test's "read this" page (9 documents), and 8 pictures that
ship with macOS as account pictures (an owl, a zebra, a penguin, a sunflower, a red rose, a cactus, a guitar, a
basketball).

| | Meal or not | Meal, document or other | Median per photo |
|---|---|---|---|
| ML Kit image labels | 22/24 (the oatmeal as not food, the sunflower as food) | — (no text read: a document is "other") | 0.1 s |
| d1, photo sent at 768 px | **24/24** | **24/24** | 3.8 s |
| d1, photo sent at 512 px | **24/24** | **24/24** | 2.0–2.3 s |
| **d1, photo sent at 384 px** (used) | **24/24** | **24/24** | **0.7–1.0 s** |

At 384 px d1 was as sure as at 768: every document 0.95 or more, every other picture 0.95 or more, the meals 0.87 or
more except the oatmeal (0.73 meal, 0.26 other). A photo becomes about 680 tokens for d1 at 768 px, which is what the
smaller size saves. Through the app's own path (`PhotoSort.kind`, as Ask's camera calls it) all 24 were sorted right.

ML Kit is removed from the build. d1's image part is part of the main download with d1; without it (an install from
before), Ask asks the user what the photo is, as it already did when sorting failed.

**Read this honestly:** 24 photos, all clean and well lit; the documents are rendered images, not camera shots of paper.

Raw output: `photo-sort-run1.txt` (768 px, with ML Kit), `photo-sort-run2.txt` (512 and 384 px, with ML Kit),
`photo-sort-run3.txt` (after ML Kit's removal, with the app's own path).
