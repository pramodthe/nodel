# Live mode, end to end

`LiveBench` (`--es spike live`, debug builds): five requests spoken by a macOS voice (`say -v Samantha`, 16 kHz WAV in
the app's `files/live/`) go through Live as if the microphone had heard them: LFM3-Omni writes each down, Ask's
conversation answers it (phone actions really run), and LFM3-Omni says the reply out loud. Only the microphone and the
pause detector are skipped. realme GT 7 Pro, 7 December 2026.

| Said | Run 1 | Run 4 (after the fixes) |
|---|---|---|
| "What day is it today?" | "Today is Monday 7 December 2026." · 18.2 s whole turn | same · **5.7 s** |
| "Turn on the flashlight." | "Flashlight on" · 5.0 s | same · **2.4 s** |
| "Turn off the flashlight." | "Flashlight off" · 4.8 s | same · **2.4 s** |
| "Who is Priya?" (nobody of that name in memory) | the general agent: "I can look up who Priya is in your notes if you'd like…" · 25.8 s | **"I couldn't find that in your notes."** · 11.8 s |
| "Remind me to call the dentist tomorrow at 10." | "Done." (a form waited in Ask) · 4.3 s | **"It's ready on the Ask screen for you to check and confirm."** · 6.0 s |

A whole turn includes saying the reply. In run 4, LFM3-Omni wrote each request down in 0.3–0.5 s, word for word, and
the first sound came 0.11–0.14 s after the answer was ready.

**What was wrong, and the fix:**

| Problem | Fix |
|---|---|
| The speech was made 3–4 times slower than it plays (4.0 s of speech took 14.6 s), so it would stutter: after each turn, memory learned from it with LFM3 and d1 on the NPU while Omni spoke | While Live is on (`LiveActivity`), learning from chat turns and from notes waits until it ends. Speech is now made as fast as it plays. |
| "Who is Priya?" about someone memory doesn't know went to the general agent (the router's d1) | A who-is question stays with memory, which also searches the notes. |
| The memory agent then wrote "I can look up who Priya is… I don't have that information", which wasn't taken as "nothing found" (it opened with an offer, and used a curly apostrophe) | `AskEngine.declined` takes an opening offer with a refusal after it as a non-answer, and reads curly apostrophes; Ask then searches the notes and says plainly it found nothing. |
| Live said "Done." for a form waiting to be confirmed | It says the form is on the Ask screen to check and confirm. |

Also measured the same morning: a 43-second voice note, cut in two at a pause, written down in 4.6 s with 1% of words
wrong ([`../voice/omni-run4-long.txt`](../voice/omni-run4-long.txt)).

## Talk that isn't for Nodel, and misheard words (run 5, 7 December evening)

In use, Live heard "Yes. Yes. So" from people talking nearby and sent it to memory (LFM3 thinking, then an answer
nobody asked for), and wrote down "turn off the light" as "Tomma flight", which got "I couldn't find that in your
notes". Four clips were added, spoken by the same macOS voice:

| Said | Before | Run 5 |
|---|---|---|
| "Yes. Yes. So." | sent to memory by the router | **not answered**; listening again in 0.4 s |
| "Um, okay." | (the same kind) | **not answered**; 0.3 s |
| "Tomma flight." (written down "Tom a flight") | "I couldn't find that in your notes." | **"Sorry, I didn't catch that. Could you say it again?"** |
| "Thank you." | the general agent's LFM3: "Hello! I'm Nodel, your friendly assistant on the phone…", 30 s to say | **"You're welcome."**, 2.6 s |

The five clips above answered as in run 4 (a phone action 2.4–3.0 s a turn). The rules, all in code
(`live/LiveReplies`, `agent/general/GeneralAgent.pleasantry`): words that only fill a pause ("yes", "so", "um",
"okay"…) get no reply unless Nodel has just asked a question; three words or fewer, with no question mark and no first
word of a question or a request, that find nothing in the notes, were most likely heard wrong; thanks and a bare
greeting are answered without the model. Not covered: someone nearby saying a whole sentence, which Live still
answers. Raw output: [`live-run5.txt`](live-run5.txt).

## With the camera (`--es spike live-camera`)

The camera on, and a picture standing in for what it sees when each request is heard (`files/live-camera/`, a picture
with the clip's name):

| Said | In view | Nodel said | Answered in |
|---|---|---|---|
| "What is this?" | a margherita pizza | "This is a small pizza with tomato sauce, melted cheese, and basil leaves." | 1.3 s |
| "What am I holding?" | a burger | "You are holding a burger." | 1.0 s |
| "Read this." | B16's Argos receipt | "The image shows an ARGOS order for a Kettle 1.7L stainless at £32.00, with a total of £32.00 and visa contactless 4417. It ends with a thank you message and the date 22/11/2026 at 14:08." | 2.3 s |
| "What colour is this?" | a salad platter | "The plate is white, and the salad contains green lettuce, red tomatoes and olives, with slices of brown bread and a white cup." | 1.7 s |
| "Turn on the flashlight." / "Turn off the flashlight." | nothing | "Flashlight on" / "Flashlight off" (the phone action, not the camera) | 1.5 s / 0.2 s |

The first sound came about 0.1 s after each answer, and speech was made as fast as it plays. Raw output:
[`live-camera-run1.txt`](live-camera-run1.txt).

**Not covered:** the microphone's pause detector in a real room with a real voice (it worked in use, and ignores room
noise since the no-speech fix), a real camera picture (these are stock photos and a drawn receipt), and replies that
need a confirmation by voice (they wait in Ask).

Raw output: [`live-run1.txt`](live-run1.txt), [`live-run2.txt`](live-run2.txt), [`live-run4.txt`](live-run4.txt).

## Runs 6–7 (7 December, after Personal's graph and Maya's 7 new notes)

The first run after Personal found a regression: "Remind me to call the dentist tomorrow at 10" was answered by Personal
as a question about the dentist's number ("I don't have the dentist tomorrow at 10. in your notes or documents").
Personal now takes only questions ("remind me what…", "remind me of…"), not requests, and in runs 6 and 7 the reminder
is made again. In both, the misheard clip "Tom a flight" was answered from an unrelated note about Tom instead of
"Sorry, I didn't catch that" (it had been caught in the run before): LFM3 answered a fragment, and Live's rule for a
misheard clip applies only when the notes give nothing. **8/9.** An ID number or a password is now shown in Live, not
read aloud. Raw: [`live-run6.txt`](live-run6.txt), [`live-run7.txt`](live-run7.txt).

## Run 8 (8 December, the agents writing their replies)

**9/9**: the reminder made, the misheard "Tom a flight" caught ("Sorry, I didn't catch that"), filler unanswered.
Raw: [`live-run8.txt`](live-run8.txt).

