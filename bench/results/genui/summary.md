# B13 — GenUI writer benchmark (2026-11-22)

Reference device: realme GT 7 Pro. Writer: cloud Gemini (`gemini-3.5-flash-lite`, Firebase AI Logic, Gemini Developer API free tier) over a sealed, redacted, **shape-only** payload. Gate, fallback and rendering run on the phone. Harness: `app/src/main/java/app/brain2/spike/GenUiBench.kt` (`--es spike b13`). Full log: `b13-run2.txt`.

20 requests over the Maya memory, covering people, preparation, connections, money, promises, the people table, a period timeline, evidence, and 6 action requests (reminder ×2, event ×2, expense, note). Queries are built directly from the request (text + date range), so this measures the **writer + gate**, not Nano's parser.

| Metric | Result |
|---|---|
| Valid cloud-written screens | **100%** (20/20) |
| Relevant (an expected component present) | **95%** (19/20) |
| Deterministic fallback alone, relevant | 100% |
| Needed the one repair round | 10% |
| Fell back to the on-device default | 0% |
| Dataset values found in the writer's input | **0** (shape-only privacy) |
| Writer latency | p50 **2.0 s**, p90 10.3 s |

**Findings**
- The one miss: "How do I know Rosa?" → `QuoteCard + FactList` (the user's own words about her) instead of the expected `PathView` / `PersonCard`. That is defensible, but not what the case expected.
- The deterministic fallback is as *relevant* on this set, because the requests are close to its patterns. The writer's value is **composition**: "I spent £12.50 on lunch" → `ExpenseForm + MoneySummary`; "What did I say about Daniel?" → `PersonHeader + QuoteCard`; titled sections; combinations the fallback never makes.
- **Slow tail:** some free-tier calls took 8–11 s. Ask now shows the on-device screen at once (~0.7 s) and swaps in the cloud-written one when it arrives.
- **Quota:** an unpaced first run hit the free tier's per-minute limit ("You exceeded your current quota") after ~17 calls. The writer then fell back on-device (~0.7 s) and stayed relevant. The benchmark now paces calls 6 s apart.
