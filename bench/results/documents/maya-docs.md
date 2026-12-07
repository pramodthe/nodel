# Maya's mock documents, read by LFM3-Omni

`MayaDocsBench` (`--es spike maya-docs`, debug builds) keeps the 13 documents in `testdata/maya/documents` through the
real pipeline: LFM3-Omni reads each page, the rules and LFM3 sort it, then lab results, medicines and eight questions
are read back. realme GT 7 Pro, 7 December 2026. (`--es spike tidy` removed B16's synthetic documents and the test
conversation first.)

**Reading and sorting** (all 13 in 144 s): every document got the right type: three lab reports as PDFs, a lab report as
a photo and a clinic letter as medical; a prescription label and a repeat slip as prescriptions; three receipts, a
ticket, an invoice and a warranty. Totals £32.00, £28.49, £10.75 and £84.20 were right. The clinic letter's blood test
(4 Dec) had passed, so the next review (12 March 2027, 10:30) was kept as its appointment.

**Lab results:** four reports, every result read (12, 12, 12 from the PDFs; 14 from the photo, a different layout with
H and L flags), each with its value, unit, range and whether it is high, low or in range, matching the paper: in
November, 7 of 12 outside the range (TSH 6.8 high, free T4 11.2 low, vitamin D 22 low, cholesterol 5.6 high, LDL 3.8
high, HDL 1.1 low, ferritin 14 low). LFM3-Omni wrote each table row on one line with " | " between cells, as the
lab-report reader expects.

**Medicines:** three, from the two prescriptions: colecalciferol 1,000 unit capsules, ferrous fumarate 210 mg tablets,
levetiracetam 500 mg tablets, each with its directions; the levetiracetam repeat due 18 December.

**Questions** (through Ask, as Live hears them):

| Asked | Run 1 | Run 2 (after the fix) |
|---|---|---|
| What's my TSH? | "…6.8 mIU/L, above the lab's range of 0.40 – 4.00. Last time it was 5.1." | same |
| Is my vitamin D low? | "…22 nmol/L, below the lab's range of 50 – 125. Last time it was 29." | same |
| When is my levetiracetam repeat due? | "…The repeat is due 18 Dec, in 11 days." | same |
| What medicines am I on? | "You have 3 medicines on your prescriptions…" | same |
| Show me the receipt for the kettle | found it ("I found one document. They're…") | found it ("I found it. It's on the Ask screen.") |
| When is my train? | "I couldn't find that in your notes." after 54 s | **"Your Southern ticket was for Friday 27 November at 08:12, which has passed."** 0.2 s |
| How much was the energy bill? | the general agent: "I don't have access to your personal records… check your billing app" | **"Your Octopus Energy bill from 10 November 2026 came to £84.20."** 0.2 s |
| Find my blood test letter | the November report: "7 of 12 results are outside the lab's range" | same |

**The fix:** a question asking an amount or a time about a kind of document ("bill", "receipt", "ticket"…, or "my
train") is answered from that document's fields on the phone (`retrieval/DocFacts`), with its card, before the
router: no model. A past departure, which isn't kept as an appointment, is read again from the ticket's text.

**Read this honestly:** these documents are synthetic and cleanly printed; real photos are skewed and badly lit. The
lab report "photo" is a clean image, not a camera shot.

Raw output: [`maya-docs-run1.txt`](maya-docs-run1.txt), [`maya-docs-run2.txt`](maya-docs-run2.txt).

## Three more documents (7 December)

For Personal's benchmark ([personal](../personal/personal.md)) Maya got a contents insurance renewal, a dentist's
appointment card and a bike receipt (fictional organizations). All three were read and sorted in 72 s with the other 13
already kept: the insurance as a letter (Harbour Mutual Insurance, £9.40 a month), the card as medical with its
appointment (Tuesday 19 January 2027 at 10:40), the receipt as a receipt (Pedal Works, £454.99). **16/16** right types;
the 8 questions were answered as before, the energy bill now with its due date. Raw: [`maya-docs-run3.txt`](maya-docs-run3.txt).

