# Can d1 and LFM3 run at night with Nodel closed? No, not on ColorOS without an exemption

The first question before Nodel does work by itself (follow-ups it plans, a nightly tidy): with the phone locked, on
charge and Nodel closed, can its models run? Nodel runs each model in an engine that is a foreground service, and
Android refuses to start one with Nodel in the background
([background-blocked.md](background-blocked.md)). realme GT 7 Pro (ColorOS), December 2026.

## How it is measured

`spike/NightSpike.kt` (debug builds) runs trials at set times. Each trial is one way of starting the models (an arm):

| Arm | How the engines start | What the user must change |
|---|---|---|
| `work` (control) | A WorkManager job starts them as Nodel does, as foreground services | Nothing |
| `bind` | A WorkManager job binds them to Nodel's process (`Engine.Mode.BIND`), with no foreground service | Nothing |
| `alarm` | An exact alarm starts them (Android lets an app start foreground services for a few seconds after one fires); a WorkManager job then does the work | "Alarms & reminders" for Nodel |
| `work` on the battery allowlist (exemption) | As `work`, with Nodel's battery set to Unrestricted (and ColorOS "Allow background activity") | Battery: Unrestricted |

**W1, one trial (about 30 s):** load LFM3 and d1; ask d1 32 yes/no questions and 4 choices about synthetic sentences;
ask LFM3 for up to 256 tokens twice; stop both; then end Nodel's process, so the next trial starts cold.

**W2, survival:** paced d1 and LFM3 work for 30 minutes, in 9-minute stretches (WorkManager stops a job at 10). It
pauses above 40 °C until under 38 °C, and stops above 42 °C.

Each trial writes only counts, timings and temperatures (no note text) to `files/night/spike.jsonl`:
- a start line: how late it started, process age, engines already running, battery allowlist, exact alarms, standby
  bucket, locked, plugged in, temperature;
- a beat every 30 s (with a temperature sample every 10 s);
- an end line with the verdict.

## Decision rule (written before the first counted night)

A trial **succeeds** when all of these hold:
- it started within 20 minutes of the time it was due;
- both models loaded and all 36 d1 answers and both LFM3 answers came back;
- no gap between samples was longer than 60 s (no freeze);
- the battery stayed at or under 42 °C. ColorOS freezes Nodel at about 44 °C, and only two models run, never three.

The decision:
- **GO with `bind`:** at least 7 of 8 counted `bind` trials succeed, and W2 with `bind` holds 30 minutes at or under
  42 °C on both nights. `bind` asks nothing of the user, so it is tried first. `alarm` and the exemption are tried only
  if `bind` fails, on later nights, with the same rule.
- **GO, opt-in only:** only the exemption passes. Settings would offer "Let Nodel think overnight (needs Unrestricted
  battery)".
- **NO-GO** otherwise: work Nodel does by itself stays rules and graph queries, and model steps wait until Nodel is
  next opened.
- If the control (`work` without the allowlist) succeeds, explain why before deciding.

**Protocol for the counted nights** (before the daytime checks below, which ruled out `bind`):
- Lock the phone, close Nodel, unplug USB (adb attached keeps the phone awake) and put it on a wall charger.
- Each night has 6 slots from 00:30, 45 minutes apart: `work`, `bind`, `bind`, `w2:bind`, `bind`, `bind`.
- Two nights: `bind` ×8, `work` ×2, W2 ×2.

## Daytime checks (not counted)

10 December, phone locked, Nodel in the background, on USB power:

| Arm | Result |
|---|---|
| `bind` (process 40 s old) | Both loaded on the NPU (LFM3 3.1 s, d1 3.8 s); 36/36 and 2/2 at 28 tok/s; 25 s; 30.1 °C. The engines ended on unbinding, but `Engine.stop` then tried the foreground-service stop and reported them still running: fixed. |
| `work` (cold: WorkManager started Nodel's process from the background) | Both refused (`background_blocked`), as expected |
| `bind`, again (process 40 s old) | Both loaded (2.8 s, 3.3 s); 36/36 and 2/2; longest gap 10 s; the engines ended |
| `bind` (cold, run with `w2:bind`) | Started 156 s late, at the same moment as the survival run, and shared the models with it. ColorOS froze Nodel 11 s after the cold start (`OplusHansManager … SM_EVENT_LCD_OFF_UNIFIED_FREEZE … freeze uid … app.nodel pids: [main, :llm, :d1]`), which stopped both jobs. The survival run never wrote another beat. Trials now run one at a time. |
| `bind`, due 8 minutes after the screen went off | ColorOS had frozen Nodel 47 s after the screen went off. The job, due at 16:34:07, became ready but didn't run until 16:36:11, when ColorOS unfroze Nodel for it ("reason: Job"). It froze Nodel and both engines again 5 s later. The trial finished only when the phone woke at 16:40:56 ("reason: TopActivity"): a 285 s freeze, failed. |

**What this shows.** ColorOS's power manager (Hans) freezes an app that has no exemption within about a minute of the
screen going off. It then unfreezes it for a job only every few minutes, for about 5 seconds, and freezes the engine
processes with it, bound or not. `bind` and `work` can't run models at night on this phone. The two daytime successes
came within a minute of the screen going off.

**`alarm`, with "Alarms & reminders" switched on by the user** (adb can't change it on ColorOS: `uid 2000 does not
have android.permission.MANAGE_APP_OPS_MODES`). The alarm was due 10 minutes after the screen went off:
- It fired 159 s late: ColorOS widened the exact alarm to a 7.5-minute window (`windowLength 450000`).
- When it fired, ColorOS unfroze Nodel ("reason: Alarm"). Android allowed both engines to start as foreground services
  (`Background started FGS: Allowed … uidState: RCVR`), and they loaded in 3.8 s and 4.0 s.
- 8 s after the alarm, ColorOS froze Nodel again, foreground services and all (`freeze uid … pids: [:llm, :d1, main]`),
  and stopped the job. In those 8 s d1 answered 36/36 and LFM3 1/2. Failed.

**What this shows, after both checks.** ColorOS's power manager (Hans) freezes an app that has no exemption within
about a minute of the screen going off. After that it unfreezes Nodel only briefly: about 5 s for a job, and about 8 s
for an exact alarm, which arrives up to 7.5 minutes late. It freezes the engine processes with the app, bound or
running as foreground services. So none of `bind`, `work` or `alarm` can run the models at night on this phone.

**What is left:** the exemption. That is ColorOS "Allow background activity" plus battery Unrestricted for Nodel, which
only the user can switch on. If it works, the rule above gives "GO, opt-in only".

## Decision: NO-GO

Taken on 10 December from the daytime checks, without the counted nights. They would only have repeated what the
checks show: on this phone, none of the ways that need no exemption keeps a model running for more than about
8 seconds with the screen off.

The exemption was not tried. Most people won't change their battery settings, so whatever Nodel does by itself must
work without it.

So work Nodel does by itself (follow-ups it plans, a nightly tidy, goal nudges) uses rules and graph queries in the
background. Any model step (d1 deciding whether something is worth asking, for instance) waits until Nodel is next
opened.

The spike's code is kept out of the app, on a local branch (`evals/night-spike`): the harness `spike/NightSpike.kt`
and the engines' bind mode (`Engine.Mode.BIND`).

Raw: [`runs/`](runs/).
