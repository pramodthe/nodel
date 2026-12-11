# Place reminders

When the user arrives at a place memory knows, check-ins say what's due there, if anything. Built on the reference
phone with Maya's synthetic data, 11 December 2026.

## How it works

- **Where a place is** is learned on the phone: "I'm here…" in You → Places saves where the user stands as one of the
  places memory knows. Nothing is looked up online. Maya's four demo places were added with synthetic locations on
  Brighton streets (`--es place_add`).
- **Arriving** is a minute inside a 150 m circle. Google Play Services watches the places (geofences) and wakes Nodel
  even when ColorOS has frozen it.
- **What's said** is decided by rules (`PlaceRules`), never a model: a prescription repeat due within 14 days from that
  pharmacy, an appointment there within 30 days, or open to-dos that name the place. With nothing due, nothing is said.
- **Pacing:** once a day per place, and quiet hours apply. The daily budget doesn't hold a place reminder back, and it
  doesn't use the budget up, because it's of use only while the user is there. It's dropped if unsent after an hour.

## Checked

| Check | Result |
|---|---|
| Unit tests (`PlaceRulesTest`) | a repeat at its pharmacy; an appointment there; a to-do naming it; nothing due says nothing; an ordered repeat is in hand; the budget doesn't hold a place reminder, quiet hours do |
| Database | moved to version 9 on the phone with all data kept |
| Arriving at Boots Pharmacy (`--es place_enter`) | queued "You're near Boots Pharmacy: Your Levetiracetam repeat is due on Fri 18 Dec.", posted though the day's budget was spent |
| You → Places | the switch, the four places, "I'm here…" |

## Not yet checked

- **A real arrival.** ColorOS refuses `pm grant` and mock locations over adb, so the geofences haven't been registered
  or triggered on the phone. That needs the user to allow the location "all the time" in You → Places, then to be at
  a place (or a mock-location app).
- **"I'm here…" on the phone,** for the same reason: it needs the location permission.
- **A known limit:** a place names a record by its distinctive words, so a to-do "buy new boots" would be said at
  Boots Pharmacy too.
