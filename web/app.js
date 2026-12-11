// Maya's memory, rebuilt in the browser with Relate (WebAssembly) and asked about by the same rules as Nodel's History
// helper on the phone (app/src/main/java/app/nodel/history/HistoryRules.kt). No model: rules and Cypher.
import init, { RelateDb } from "https://cdn.jsdelivr.net/npm/@relate/relate-wasm@1.6.0/relate.js";

// Answers are as on the day this memory was exported, so they read the same whenever the page is opened.
const TODAY = "2026-12-11";
const $ = (id) => document.getElementById(id);
let db, known = [], notes = [], calendar = [];

function status(text) { $("status").textContent = text; }

function run(query, params) {
  const r = JSON.parse(db.execute(query, params ? JSON.stringify(params) : null));
  if (r.error) throw new Error(r.error);
  return r.rows;
}

function* chunks(list, size) { for (let i = 0; i < list.length; i += size) yield list.slice(i, i + size); }
const tick = (name) => "`" + name.replace(/`/g, "``") + "`";

// Rebuilds the exported graph as Nodel's own export does: nodes grouped by labels, joined by their old ids through an
// index, date-times turned back into date-times.
async function load() {
  status("Loading Relate (WebAssembly)…");
  await init();
  db = new RelateDb();
  status("Rebuilding Maya's memory graph…");
  const graph = await (await fetch("maya-memory.json")).json();
  const t0 = performance.now();
  run("CREATE INDEX web_copy IF NOT EXISTS FOR (n:WebCopy) ON (n.__eid)");
  const byLabels = new Map();
  for (const n of graph.nodes) {
    const key = n.labels.slice().sort().join("|");
    if (!byLabels.has(key)) byLabels.set(key, []);
    byLabels.get(key).push({ id: n.id, props: n.props, dates: n.dates });
  }
  for (const [key, rows] of byLabels) {
    const labels = key.split("|").map(tick).join(":");
    for (const chunk of chunks(rows, 200))
      run(`UNWIND $rows AS row CREATE (n:${labels}:WebCopy) SET n = row.props, n.__eid = row.id
           WITH n, row UNWIND row.dates AS d SET n[d] = datetime(row.props[d])`, { rows: chunk });
  }
  const byType = new Map();
  for (const r of graph.rels) {
    if (!byType.has(r.type)) byType.set(r.type, []);
    byType.get(r.type).push(r);
  }
  for (const [type, rows] of byType)
    for (const chunk of chunks(rows, 200))
      run(`UNWIND $rows AS row MATCH (a:WebCopy {__eid: row.a}) MATCH (b:WebCopy {__eid: row.b})
           CREATE (a)-[r:${tick(type)}]->(b) SET r = row.props WITH r, row UNWIND row.dates AS d SET r[d] = datetime(row.props[d])`, { rows: chunk });
  run("MATCH (n:WebCopy) REMOVE n:WebCopy, n.__eid");
  const c = run(`MATCH (e:Entity) WITH count(e) AS e MATCH (f:Fact) WITH e, count(f) AS f MATCH (s:Source) RETURN e, f, count(s) AS s`)[0];
  status(`${c.e} people, places and things, ${c.f} facts and ${c.s} notes and documents, rebuilt in ${Math.round(performance.now() - t0)} ms.`);
  known = run(Q.known).map((r) => ({ name: r.name, type: r.type, names: uniq([r.name, ...(r.aliases || []), ...(r.merged || [])]) }));
  notes = run(Q.notes);
  // Maya's made-up calendar (testdata/maya/calendar.jsonl): what Plans reads from the phone's calendar for a question.
  calendar = (await (await fetch("maya-calendar.jsonl")).text()).split("\n").filter((l) => l.trim().startsWith("{")).map((l) => JSON.parse(l));
  ready();
}

const uniq = (xs) => [...new Map(xs.filter((x) => x && x.trim().length >= 2).map((x) => [x.trim().toLowerCase(), x.trim()])).values()];

// The queries the answers are made from, shown under each answer.
const Q = {
  known: `MATCH (e:Entity) WHERE NOT (e)-[:MERGED_INTO]->() AND toLower(e.name) <> 'user'
OPTIONAL MATCH (x:Entity)-[:MERGED_INTO]->(e)
RETURN e.name AS name, e.type AS type, coalesce(e.aliases, []) AS aliases, collect(x.name) AS merged`,
  notes: `// The user's own notes (not documents, which carry the day they were added), oldest first
MATCH (c:Source {kind: 'note'})-[:HAS_MESSAGE]->(m:Message)
RETURN toString(date(m.created_at)) AS day, m.content AS text ORDER BY day`,
  places: `// Where the user lives, lived or will live: each fact with its own start ("From 9 January ...")
MATCH (:Entity {name: 'user'})-[:SUBJECT_OF]->(f:Fact {type: 'RESIDES_AT'})-[:OBJECT]->(p:Entity)
OPTIONAL MATCH (m:Message)-[st:STATES]->(f)
WITH p, f, m, st ORDER BY CASE WHEN m.id = f.dated_by THEN 0 ELSE 1 END, m.created_at
RETURN p.name AS place, toString(date(f.valid_from)) AS from, toString(date(f.valid_until)) AS until,
       collect(st.evidence)[0] AS said, collect(toString(date(m.created_at)))[0] AS saidOn`,
  facts: `// Every fact about one of them, with its own dates
MATCH (e:Entity {name: $name})-[:SUBJECT_OF|OBJECT]-(f:Fact)
MATCH (s:Entity)-[:SUBJECT_OF]->(f) OPTIONAL MATCH (f)-[:OBJECT]->(o:Entity)
RETURN s.name AS s, f.type AS type, coalesce(o.name, f.value_text) AS o,
       toString(date(f.valid_from)) AS from, toString(date(f.valid_until)) AS until, f.ended AS ended
ORDER BY from`,
  linked: `// Who someone is through another: "Rosa's husband" is Rosa's PARTNER_OF
MATCH (a:Entity {name: $name})-[:SUBJECT_OF|OBJECT]-(f:Fact)-[:SUBJECT_OF|OBJECT]-(b:Entity)
WHERE f.type IN $types AND b <> a AND f.valid_until IS NULL AND b.type = 'PERSON'
RETURN DISTINCT b.name AS name`,
  staff: `// People whose link to a place held in a period, by the facts' own days
MATCH (p:Entity {type: 'PERSON'})-[:SUBJECT_OF]->(f:Fact)-[:OBJECT]->(:Entity {name: $place})
WHERE f.type IN ['EMPLOYED_BY', 'MEMBER_OF'] AND toLower(p.name) <> 'user'
  AND (f.valid_from IS NULL OR date(f.valid_from) <= date($to))
  AND (f.valid_until IS NULL OR date(f.valid_until) >= date($from))
RETURN DISTINCT p.name AS name`,
};

// ---- Names and sentences, as HistoryRules matches them ----
const esc = (s) => s.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
function named(text, name) {
  return name.length >= 2 && new RegExp(`(?<![\\p{L}\\p{N}])${esc(name)}(?![\\p{L}\\p{N}])`, "iu").test(text);
}
const TITLES = new Set(["dr", "mr", "mrs", "ms", "miss", "prof"]);
const bare = (s) => s.toLowerCase().replace(/[^\p{L}\p{N}' ]/gu, " ").replace(/\s+/g, " ").trim()
  .replace(/^((?:dr|mr|mrs|ms|miss|prof) )[a-z] /, "$1");
// Every word of the name but a title, whatever its dots and initials ("Dr. Okafor" names Dr Okafor).
function byWords(text, name) {
  const words = bare(name).split(" ").filter((w) => w && !TITLES.has(w));
  const t = " " + bare(text).replace(/(?<=^| )[a-z] /g, "") + " ";
  return words.length > 0 && words.every((w) => t.includes(` ${w} `) || t.includes(` ${w}'s `));
}
const mentions = (text, name) => named(text, name) || byWords(text, name);
const SPLIT = /(?<![A-Z]\.)(?<!(?:Dr|Mr|Ms|St)\.)(?<!Mrs\.)(?<!Prof\.)(?<=[.!?])\s+|\n+/;
function sentence(text, names) {
  const ss = text.trim().split(SPLIT).map((s) => s.trim()).filter(Boolean);
  const i = ss.findIndex((s) => names.some((n) => mentions(s, n)));
  if (i < 0) return null;
  const s = i > 0 && /^(he|she|they|his|her|their|it|its)\b/i.test(ss[i]) ? `${ss[i - 1]} ${ss[i]}` : ss[i];
  return s.length <= 200 ? s : s.slice(0, 197).replace(/\s+\S*$/, "") + "…";
}
function opening(text) {
  let out = "";
  for (const s of text.trim().split(SPLIT).map((x) => x.trim()).filter(Boolean)) {
    if (out && out.length + s.length > 200) break;
    out += (out ? " " : "") + s;
  }
  return out.length <= 220 ? out : out.slice(0, 197).replace(/\s+\S*$/, "") + "…";
}
function day(iso) {
  const d = new Date(iso + "T12:00:00Z");
  const s = d.toLocaleDateString("en-GB", { weekday: "short", day: "numeric", month: "short", timeZone: "UTC" });
  return iso.slice(0, 4) === TODAY.slice(0, 4) ? s : `${s} ${iso.slice(0, 4)}`;
}
const and = (xs) => xs.length <= 1 ? xs.join("") : xs.slice(0, -1).join(", ") + " and " + xs[xs.length - 1];

// ---- Periods ----
const MONTHS = ["january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december"];
const pad = (n) => String(n).padStart(2, "0");
function period(text, ahead = false) {
  const m = new RegExp(`\\b(${MONTHS.join("|")})(?:\\s+(\\d{4}))?\\b`).exec(text.toLowerCase());
  if (!m) return null;
  const month = MONTHS.indexOf(m[1]) + 1, now = Number(TODAY.slice(5, 7)), year0 = Number(TODAY.slice(0, 4));
  const year = m[2] ? Number(m[2]) : ahead ? (month >= now ? year0 : year0 + 1) : (month <= now ? year0 : year0 - 1);
  const last = new Date(Date.UTC(year, month, 0)).getUTCDate();
  const label = m[1][0].toUpperCase() + m[1].slice(1) + (m[2] || year !== year0 ? ` ${year}` : "");
  return { from: `${year}-${pad(month)}-01`, to: `${year}-${pad(month)}-${pad(last)}`, label };
}
function dateOf(text) {
  const t = text.toLowerCase(), months = MONTHS.join("|");
  const m = new RegExp(`\\b(\\d{1,2})(?:st|nd|rd|th)?(?: of)? (${months})(?:,? (\\d{4}))?\\b`).exec(t)
    || new RegExp(`\\b(${months}) (\\d{1,2})(?:st|nd|rd|th)?(?:,? (\\d{4}))?\\b`).exec(t);
  if (!m) return null;
  const [d, mon, y] = /^\d/.test(m[1]) ? [m[1], m[2], m[3]] : [m[2], m[1], m[3]];
  let iso = `${y || TODAY.slice(0, 4)}-${pad(MONTHS.indexOf(mon) + 1)}-${pad(Number(d))}`;
  if (!y && iso > TODAY) iso = `${Number(TODAY.slice(0, 4)) - 1}${iso.slice(4)}`;
  return iso;
}
function addDays(iso, n) { const d = new Date(iso + "T12:00:00Z"); d.setUTCDate(d.getUTCDate() + n); return d.toISOString().slice(0, 10); }
function monday(iso) { const d = new Date(iso + "T12:00:00Z"); return addDays(iso, -((d.getUTCDay() + 6) % 7)); }

// ---- What a question asks (HistoryRules.parse) ----
function parse(question) {
  const q = question.trim().replace(/[?.!\s]+$/, "").replace(/’/g, "'").replace(/\s+/g, " ");
  const l = q.toLowerCase();
  const sub = (m, i) => q.slice(m.index + m[0].indexOf(m[i]), m.index + m[0].indexOf(m[i]) + m[i].length).replace(/^the /i, "").trim();
  let m;
  if ((m = /^who (?:did i (?:meet|first (?:write|hear) about)|(?:came|first came) up(?: in my notes)?(?: for the first time)?|(?:is|was) new(?: in my notes)?)(?: for the first time)? (?:in|during) (.+)$/.exec(l)))
    return (m = period(m[1])) && { kind: "new", ...m };
  if ((m = /^what did i know about (.+?) before (.+)$/.exec(l))) { const p = period(m[2]); return p && { kind: "before", phrase: sub(m, 1), day: p.from, label: p.label }; }
  if ((m = /^when did i (?:first )?(meet|write about|mention|hear about|hear of) (.+)$/.exec(l)))
    return m[1] !== "meet" && !l.startsWith("when did i first") ? null : { kind: "first", phrase: sub(m, 2) };
  if ((m = /^when did (.+?) first (?:come up|appear)(?: in my notes)?$/.exec(l))) return { kind: "first", phrase: sub(m, 1) };
  if ((m = /^since when (?:has|have) (.+?) been in my notes$/.exec(l))) return { kind: "first", phrase: sub(m, 1) };
  if ((m = /^when did i last (see|mention|write about|hear from|talk to|speak to) (.+)$/.exec(l))) return { kind: "last", phrase: sub(m, 2) };
  if ((m = /^(?:what happened with (.+?) over time|what(?:'s| is) the (?:history|story|timeline) of (.+?)|how did (.+?) go,? from start to finish|how has (.+?) changed|(?:give me )?a timeline of (.+?)|tell me the story of (.+?))$/.exec(l))) {
    const i = [1, 2, 3, 4, 5, 6].find((k) => m[k]);
    return { kind: "story", phrase: sub(m, i) };
  }
  if ((m = /^who (?:is|was) my (\p{L}+) at (.+?)(?: (?:in|during) (.+))?$/u.exec(l))) {
    const p = m[3] ? period(m[3]) : null; if (m[3] && !p) return null;
    return { kind: "staff", role: m[1], phrase: sub(m, 2), from: p ? p.from : TODAY, to: p ? p.to : TODAY, label: p ? p.label : null };
  }
  if ((m = /^where (?:will|shall) i (?:be )?liv(?:e|ing)(?: (?:from|in|after|by|on) (.+))?$/.exec(l))) {
    const p = m[1] ? period(m[1], true) : null; if (m[1] && !p) return null;
    return { kind: "live", from: p ? p.from : addDays(TODAY, 1), to: p ? p.to : "2099-12-31", label: p ? p.label : null };
  }
  if (/^where (?:do|am) i (?:live|living)(?: now)?$/.test(l)) return { kind: "live", from: null, to: null, label: null };
  if ((m = /^where am i moving(?: (to|from))?(?: (?:in|on) (.+))?$/.exec(l))) {
    const p = m[2] ? period(m[2], true) : null; if (m[2] && !p) return null;
    return { kind: "live", from: p ? p.from : TODAY, to: p ? p.to : "2099-12-31", label: p ? p.label : null, move: m[1] || "to" };
  }
  if ((m = /^what happened (?:in|during) the week of (.+)$/.exec(l))) {
    const d = dateOf(m[1]); if (!d) return null; const mon = monday(d);
    return { kind: "period", from: mon, to: addDays(mon, 6), label: `the week of ${day(mon)}` };
  }
  if ((m = /^what did i (?:write|note)(?: about)? (?:in|during) (.+)$/.exec(l))) { const p = period(m[1]); return p && { kind: "period", ...p }; }
  if ((m = /^(?:who|what) is (.+)$/.exec(l))) return { kind: "whois", phrase: sub(m, 1) };
  return null;
}

// Who or what a phrase means: the known one whose name it contains, the longest first; through a link for "Rosa's husband".
const ROLES = { husband: ["PARTNER_OF"], wife: ["PARTNER_OF"], partner: ["PARTNER_OF"], boyfriend: ["PARTNER_OF"], girlfriend: ["PARTNER_OF"],
  sister: ["SIBLING_OF", "RELATIVE_OF"], brother: ["SIBLING_OF", "RELATIVE_OF"], mum: ["PARENT_OF"], mother: ["PARENT_OF"],
  dad: ["PARENT_OF"], father: ["PARENT_OF"], manager: ["MANAGES"], boss: ["MANAGES"] };
function resolve(phrase, used) {
  const rel = /^(.+?)'s (\p{L}+)$/u.exec(phrase.trim());
  const base = rel ? rel[1] : phrase;
  let best = null;
  for (const k of known) for (const n of k.names) if (n.length >= 3 && mentions(base, n) && (!best || n.length > best.n.length)) best = { k, n };
  if (!best) return null;
  if (!rel || !ROLES[rel[2].toLowerCase()]) return { k: best.k };
  used.push(Q.linked);
  const linked = run(Q.linked, { name: best.k.name, types: ROLES[rel[2].toLowerCase()] }).map((r) => r.name);
  const k = known.find((x) => linked.includes(x.name));
  return k ? { k } : { missing: phrase };
}
const said = (ms, names) => (m) => `• ${day(m.day)}: “${sentence(m.text, names) || opening(m.text)}”`;
const about = (names) => notes.filter((m) => names.some((n) => mentions(m.text, n)));

// ---- The calendar (Plans' answers from the phone's calendar) ----
const SEEING = /^when\s+(?:am i|are we|will i|do i|shall we)\s+(?:next\s+)?(?:seeing|meeting|see|meet|catching up with|visiting)\s+(.+?)(?:\s+next)?\s*\??$/i;
const CALENDAR_NOTE = "// No Cypher for this one: on the phone, Plans reads the phone's calendar for the question and doesn't keep it.\n" +
  "// Here that calendar is Maya's made-up one (maya-calendar.jsonl), as on Fri 11 Dec 2026.";
const DAY_LONG = new Intl.DateTimeFormat("en-GB", { weekday: "long", day: "numeric", month: "long", year: "numeric", timeZone: "UTC" });
function calendarAnswer(question) {
  const m = SEEING.exec(question.trim());
  if (!m) return null;
  const who = m[1].trim();
  const r = resolve(who, []);
  const names = r && r.k ? r.k.names : [who];
  const theirs = calendar.filter((e) => names.some((n) => n.length >= 3 && new RegExp(`(?<![\\p{L}])${n.replace(/[.*+?^${}()|[\]\\]/g, "\\$&")}(?:'s)?(?![\\p{L}])`, "iu").test(e.title)));
  const coming = theirs.filter((e) => e.start.slice(0, 10) >= TODAY);
  const name = r && r.k ? r.k.name : who;
  if (!coming.length) return { text: theirs.length ? `Nothing coming up with ${name} in your calendar.` : `Your calendar has nothing with ${name}.`, used: [CALENDAR_NOTE] };
  const line = (e) => `In your calendar: ${e.title}, ${DAY_LONG.format(new Date(e.start.slice(0, 10) + "T12:00:00Z")).replace(",", "")}` +
    (e.all_day ? " (all day)" : ` at ${e.start.slice(11, 16)}`) + (e.location ? `; at ${e.location}` : "") + ".";
  return { text: coming.map(line).join("\n"), used: [CALENDAR_NOTE] };
}

// ---- Answers (HistoryRules' replies) ----
function answer(question) {
  const cal = calendarAnswer(question);
  if (cal) return cal;
  const ask = parse(question);
  const used = [Q.known, Q.notes];
  if (!ask) return { text: "I answer time questions about people and things, like the ones under the box. Try one of those, or ask in their words.", used };
  if (["first", "last", "story", "before", "staff", "whois"].includes(ask.kind)) {
    const r = resolve(ask.phrase, used);
    if (!r) return { text: `Maya's memory doesn't know “${ask.phrase}”.`, used };
    if (r.missing) return { text: `Your notes don't mention ${r.missing}.`, used };
    const k = r.k, ms = about(k.names);
    if (ask.kind === "first" || ask.kind === "last") {
      const m = ask.kind === "first" ? ms[0] : ms[ms.length - 1];
      return { text: m ? `Your notes ${ask.kind} mention ${k.name} on ${day(m.day)}: “${sentence(m.text, k.names) || opening(m.text)}”` : `Your notes don't mention ${k.name}.`, used };
    }
    if (ask.kind === "story") {
      const head = ms.length === 1 ? `once, on ${day(ms[0].day)}` : `${ms.length} times from ${day(ms[0].day)} to ${day(ms[ms.length - 1].day)}`;
      return { text: ms.length ? [`${k.name} in your notes, ${head}:`, ...ms.slice(0, 10).map(said(ms, k.names)), ...(ms.length > 10 ? [`and ${ms.length - 10} more`] : [])].join("\n") : `Your notes don't mention ${k.name}.`, used };
    }
    if (ask.kind === "before") {
      const before = ms.filter((m) => m.day < ask.day);
      return { text: before.length ? [`Before ${ask.label}, your notes said of ${k.name}:`, ...before.slice(0, 10).map(said(before, k.names))].join("\n") : `Your notes don't mention ${k.name} before ${ask.label}.`, used };
    }
    if (ask.kind === "staff") {
      used.push(Q.staff);
      const people = run(Q.staff, { place: k.name, from: ask.from, to: ask.to }).map((r) => r.name);
      const at = `your ${ask.role} at ${k.name}` + (ask.label ? ` in ${ask.label}` : "");
      if (!people.length) return { text: `Your notes don't say who ${at} was.`, used };
      return { text: at[0].toUpperCase() + at.slice(1) + ": " + and(people.map((p) => { const m = about([p])[0]; return m ? `${p} (first in your notes on ${day(m.day)}: “${sentence(m.text, [p]) || opening(m.text)}”)` : p; })) + ".", used };
    }
    showCard(k.name);
    return { text: `${k.name}: what memory holds is in the card below.`, used: [...used, Q.facts] };
  }
  if (ask.kind === "new") {
    const people = known.filter((k) => k.type === "PERSON").map((k) => ({ k, first: about(k.names)[0] }))
      .filter((x) => x.first && x.first.day >= ask.from && x.first.day <= ask.to).sort((a, b) => a.first.day.localeCompare(b.first.day));
    return { text: people.length ? `New in your notes in ${ask.label}: ${and(people.map((x) => `${x.k.name} (${day(x.first.day)})`))}.` : `No one new came up in your notes in ${ask.label}.`, used };
  }
  if (ask.kind === "period") {
    const ms = notes.filter((m) => m.day >= ask.from && m.day <= ask.to);
    return { text: ms.length ? [`In ${ask.label} you wrote ${ms.length} ${ms.length === 1 ? "note" : "notes"}:`, ...ms.slice(0, 10).map((m) => `• ${day(m.day)}: “${opening(m.text)}”`)].join("\n") : `Your notes don't have anything from ${ask.label}.`, used };
  }
  if (ask.kind === "live") {
    used.push(Q.places);
    return { text: live(ask, run(Q.places)) || "Memory doesn't say where you lived then.", used };
  }
}

// Where the user lives, lived or will live (HistoryRules.live).
function live(ask, places) {
  const holds = (p, d) => (!p.from || p.from <= d) && (!p.until || p.until > d);
  const best = (ps) => { const a = ps.filter((p) => /\d/.test(p.place)); return a.length ? a : ps; };
  const said = (p) => p.said ? ` (${p.saidOn ? `your note of ${day(p.saidOn)}: ` : ""}“${p.said}”)` : "";
  const upcoming = best(places.filter((p) => p.from && p.from > TODAY && (!ask.from || p.from >= ask.from) && (!ask.to || p.from <= ask.to)))
    .sort((a, b) => a.from.localeCompare(b.from));
  if (ask.move) {
    const next = upcoming[0]; if (!next) return null;
    if (ask.move === "to") return `You're moving to ${next.place} on ${day(next.from)}${said(next)}.`;
    const before = best(places.filter((p) => p !== next && holds(p, addDays(next.from, -1))));
    return before.length ? `You're moving from ${before.map((p) => p.place).join(" and ")} to ${next.place} on ${day(next.from)}${said(next)}.` : null;
  }
  if (ask.from && upcoming.length) return `From ${day(upcoming[0].from)} you'll live at ${upcoming[0].place}${said(upcoming[0])}.`;
  const at = ask.to && ask.to <= TODAY ? ask.to : ask.from && ask.from > TODAY ? ask.from : TODAY;
  const now = best(places.filter((p) => holds(p, at)));
  if (!now.length) return null;
  const next = !ask.from && upcoming[0] ? ` From ${day(upcoming[0].from)}: ${upcoming[0].place}${said(upcoming[0])}.` : "";
  return `You ${at < addDays(TODAY, -1) ? "lived" : "live"} at ${now.map((p) => p.place).join(" and ")}${ask.label ? ` in ${ask.label}` : ""}.${next}`;
}

// ---- A card: facts with their dates, and the notes that name them ----
const VERBS = { KNOWS: "knows", RESIDES_AT: "lives at", EMPLOYED_BY: "works for", RELATIVE_OF: "is family of", SIBLING_OF: "is a sibling of",
  PARENT_OF: "is a parent of", PARTNER_OF: "is the partner of", HEADQUARTERS_AT: "is based at", LOCATED_AT: "is at", LOCATED_IN: "is in",
  BOOKED: "booked", OWNS: "owns", WANTS_TO_WORK_AT: "wants to work at", LIKES: "likes", USES: "uses", GAVE: "gave", VISITED: "visited",
  PARTICIPATED_IN: "took part in", INTERESTED_IN: "is interested in", MEMBER_OF: "is a member of", ALLERGIC_TO: "is allergic to",
  RECOMMENDED: "recommended", PLANS_TO_VISIT: "plans to visit", MANAGES: "manages" };
const who = (n) => n === "user" ? "you" : n;
function showCard(name) {
  const k = known.find((x) => x.name === name); if (!k) return;
  const facts = run(Q.facts, { name });
  const ms = about(k.names);
  const li = (f) => {
    const tag = f.until ? `<span class="tag ended">ended ${day(f.until)}${f.ended ? ` (${f.ended})` : ""}</span>`
      : f.from && f.from > TODAY ? `<span class="tag later">from ${day(f.from)}</span>` : f.from ? `<span class="tag">since ${day(f.from)}</span>` : "";
    return `<li>${esc2(who(f.s))} ${VERBS[f.type] || f.type.toLowerCase().replace(/_/g, " ")} ${esc2(who(f.o || ""))}${tag}</li>`;
  };
  $("card").innerHTML = `<h3>${esc2(k.name)}</h3><p class="kind">${k.type.toLowerCase()}${k.names.length > 1 ? `, also ${esc2(k.names.slice(1).join(", "))}` : ""}</p>
    <strong>What memory holds</strong><ul>${facts.map(li).join("") || "<li>No facts yet.</li>"}</ul>
    <strong>Notes that name ${esc2(k.name)}</strong><ul>${ms.slice(0, 10).map((m) => `<li>${day(m.day)}: “${esc2(sentence(m.text, k.names) || opening(m.text))}”</li>`).join("") || "<li>None of the user's own notes.</li>"}</ul>`;
  $("card").hidden = false;
  document.querySelectorAll("#people .chip").forEach((c) => c.setAttribute("aria-pressed", String(c.dataset.name === name)));
}
const esc2 = (s) => String(s).replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[c]));

// ---- Patterns, by the same rules as Nodel's Home card (app/src/main/java/app/nodel/patterns/PatternRules.kt) ----
const P = {
  things: `// People, organisations and places, each with every name memory has, and the organisations a person works for
MATCH (e:Entity) WHERE e.type IN ['PERSON', 'ORGANIZATION', 'LOCATION'] AND toLower(e.name) <> 'user' AND NOT (e)-[:MERGED_INTO]->()
OPTIONAL MATCH (x:Entity)-[:MERGED_INTO]->(e)
OPTIONAL MATCH (e)-[:SUBJECT_OF]->(f:Fact)-[:OBJECT]->(o:Entity) WHERE f.type IN ['EMPLOYED_BY', 'MEMBER_OF'] AND f.valid_until IS NULL
RETURN e.name AS name, e.type AS type, coalesce(e.aliases, []) AS aliases, collect(DISTINCT x.name) AS merged, collect(DISTINCT o.name) AS orgs`,
  medicines: `// Her medicines (Health's records), and the things memory knows, to find every name she writes for them
MATCH (m:Medicine) RETURN m.name AS name`,
  objects: `MATCH (e:Entity {type: 'OBJECT'}) RETURN e.name AS name`,
  texts: `// Every note and document, to see which things a sentence names with medicine words
MATCH (:Source)-[:HAS_MESSAGE]->(m:Message) RETURN m.content AS text`,
};
const SLIP = /\b(missed|miss|forgot|forgotten|skipped|late|didn't take|did not take)\b/i;
const DOSE_WORDS = ["dose", "doses", "tablet", "tablets", "pill", "pills", "meds", "medication", "medicine", "capsule", "capsules"];
const LOW = /\b(drained|exhausted|stressed|stress|overwhelmed|anxious|knackered|burn(?:ed|t) out|rough (?:morning|day|night|week)|couldn't sleep|can't sleep|so tired|really tired|completely tired)\b/i;
const MED_CONTEXT = /\b(\d+\s?mg|dose|doses|tablets?|capsules?|prescription|pharmacy|repeat)\b/i;
const has = (s, w) => s.toLowerCase().includes(w.toLowerCase()) && mentions(s, w); // the cheap test first

function patterns() {
  const things = run(P.things).map((r) => ({ name: r.name, type: r.type, orgs: r.orgs || [],
    names: uniq([r.name, ...(r.aliases || []), ...(r.merged || [])]).filter((n) => n.length >= 3) })).filter((t) => t.name.length >= 3);
  const health = run(P.medicines).map((r) => r.name);
  const sentences = run(P.texts).flatMap((r) => String(r.text || "").split(SPLIT));
  const brands = run(P.objects).map((r) => r.name).filter((o) => o.length >= 3 && sentences.some((s) =>
    has(s, o) && (MED_CONTEXT.test(s) || health.some((h) => has(s, h)))));
  const words = [...DOSE_WORDS, ...health, ...brands];
  const events = [
    { about: "a missed or late dose", notes: notes.filter((n) => n.text.split(SPLIT).some((s) => SLIP.test(s) && words.some((w) => has(s, w)))) },
    { about: "feeling drained or stressed", notes: notes.filter((n) => LOW.test(n.text)) },
  ];
  const named = new Map(things.map((t) => [t, notes.map((n) => t.names.some((w) => has(n.text, w)))]));
  const index = new Map(notes.map((n, i) => [n, i]));
  const out = [];
  for (const t of things.filter((x) => /^\p{Lu}/u.test(x.name))) {
    const people = things.filter((p) => p.type === "PERSON" && p.orgs.some((o) => o.toLowerCase() === t.name.toLowerCase()));
    const direct = (n) => named.get(t)[index.get(n)];
    const through = (n) => people.filter((p) => named.get(p)[index.get(n)]);
    const about = (n) => direct(n) || through(n).length > 0;
    const share = notes.filter(about).length / notes.length;
    if (t.type === "LOCATION" && share > 0.25) continue; // her own town comes up everywhere
    const parts = [], evidence = [];
    for (const e of events.filter((x) => x.notes.length >= 2)) {
      const hits = e.notes.filter(about), k = hits.length, n = e.notes.length;
      if (k < 2 || k * 10 < n * 6 || k / n < 2 * share) continue;
      parts.push({ about: e.about, k, n, via: [...new Set(hits.filter((h) => !direct(h)).flatMap((h) => through(h).map((p) => p.name)))] });
      for (const h of hits) evidence.push({ day: h.day, text: quote(h.text, direct(h) ? t.names : through(h).flatMap((p) => p.names)) });
    }
    if (parts.length) out.push({ thing: t.name, parts, evidence: [...new Map(evidence.map((x) => [x.day + x.text, x])).values()].sort((a, b) => a.day.localeCompare(b.day)) });
  }
  return { list: out.sort((a, b) => b.parts.length - a.parts.length || b.parts.reduce((s, p) => s + p.k, 0) - a.parts.reduce((s, p) => s + p.k, 0)),
    events, medicines: uniq([...health, ...brands]).filter((m) => !/^(medication|medicine|prescription|tablets?|pills?|meds)$/i.test(m)) };
}
function quote(text, names) {
  const s = sentence(text, names) || opening(text);
  if (names.some((n) => mentions(s.replace(/…$/, ""), n))) return s;
  const at = Math.min(...names.map((n) => text.toLowerCase().indexOf(n.split(" ").pop().toLowerCase())).filter((i) => i >= 0));
  if (!isFinite(at)) return s;
  const from = at - 90 <= 0 ? 0 : text.lastIndexOf(" ", at - 90) + 1, to = text.indexOf(" ", Math.min(text.length, at + 90));
  return (from > 0 ? "…" : "") + text.slice(from, to < 0 ? text.length : to).trim() + (to >= 0 && to < text.length ? "…" : "");
}
function showPatterns() {
  const t0 = performance.now();
  const { list, events, medicines } = patterns();
  const ms = Math.round(performance.now() - t0);
  const head = (p) => {
    const parts = p.parts.map((x, i) => `${i ? "in" : "in"} ${x.k} of ${i ? "" : "her "}${x.n} ${i ? "about" : "notes about"} ${x.about}`);
    const via = [...new Set(p.parts.flatMap((x) => x.via))];
    return `${p.thing} comes up ${and(parts)}${via.length ? ` (some through ${and(via)}, who memory says ${via.length === 1 ? "works" : "work"} there)` : ""}.`;
  };
  $("patterns").innerHTML = (list.length ? list.map((p) => `<div class="pattern"><p class="pattern-head">${esc2(head(p))}</p><ul>` +
      p.evidence.slice(0, 4).map((e) => `<li>${day(e.day)}: “${esc2(e.text)}”</li>`).join("") + "</ul></div>").join("")
    : "<p>No pattern in her notes yet.</p>") +
    `<p class="hint">A link in her notes, not a cause. ${events.map((e) => `${e.notes.length} ${e.notes.length === 1 ? "note" : "notes"} about ${e.about}`).join(", ")}; ` +
    `her medicines by the names she writes: ${esc2(medicines.join(", "))}. Worked out in your browser in ${ms} ms.</p>`;
  $("patterns-cypher").textContent = [P.things, P.medicines, P.objects, P.texts, Q.notes].join("\n\n");
}

// ---- The Cypher console ----
function runCypher() {
  const out = $("result");
  try {
    const rows = run($("cypher").value);
    if (!rows.length) { out.innerHTML = "<p>No rows.</p>"; return; }
    const cols = Object.keys(rows[0]);
    const cell = (v) => esc2(v === null || v === undefined ? "" : typeof v === "object" ? JSON.stringify(v) : v);
    out.innerHTML = `<table><thead><tr>${cols.map((c) => `<th>${esc2(c)}</th>`).join("")}</tr></thead><tbody>` +
      rows.slice(0, 200).map((r) => `<tr>${cols.map((c) => `<td>${cell(r[c])}</td>`).join("")}</tr>`).join("") + "</tbody></table>" +
      (rows.length > 200 ? `<p>First 200 of ${rows.length} rows.</p>` : "");
  } catch (e) { out.innerHTML = `<p class="error">${esc2(e.message)}</p>`; }
}

const EXAMPLES = ["When did I meet Daniel?", "Who did I meet in October?", "What happened with Halcyon over time?", "When did I last mention Sam?",
  "What did I know about Rosa before November?", "Where will I live from January?", "Where am I moving from in January?",
  "Who was my contact at Halcyon in June?", "When did I meet Rosa's husband?", "What happened in the week of 12 October?", "When am I seeing Priya?"];
const SAMPLES = {
  "Maya's facts and their dates": `MATCH (s:Entity {name: 'user'})-[:SUBJECT_OF]->(f:Fact)-[:OBJECT]->(o:Entity)
RETURN f.type AS fact, o.name AS what, toString(date(f.valid_from)) AS since, toString(date(f.created_at)) AS learned
ORDER BY since`,
  "Facts that haven't started": `MATCH (s:Entity)-[:SUBJECT_OF]->(f:Fact)-[:OBJECT]->(o:Entity)
WHERE f.valid_from > datetime('${TODAY}T23:59:59Z')
RETURN s.name AS who, f.type AS fact, o.name AS what, toString(date(f.valid_from)) AS from`,
  "Who knows whom": `MATCH (a:Entity)-[:SUBJECT_OF]->(f:Fact {type: 'KNOWS'})-[:OBJECT]->(b:Entity)
RETURN a.name AS person, b.name AS knows, toString(date(f.valid_from)) AS since ORDER BY since`,
  "A note and what it taught": `MATCH (c:Source {kind: 'note'})-[:HAS_MESSAGE]->(m:Message)-[st:STATES]->(f:Fact)
MATCH (s:Entity)-[:SUBJECT_OF]->(f) OPTIONAL MATCH (f)-[:OBJECT]->(o:Entity)
RETURN toString(date(m.created_at)) AS note, s.name + ' ' + f.type + ' ' + coalesce(o.name, '') AS fact, st.evidence AS words
ORDER BY note LIMIT 25`,
  "Plans and promises": `MATCH (x) WHERE x:Plan OR x:Promise OR x:Deadline
RETURN labels(x)[0] AS kind, x.what AS what, toString(coalesce(x.on, x.due)) AS day, x.to AS to ORDER BY day`,
  "Money spent, and where": `MATCH (s:Spending) OPTIONAL MATCH (s)-[:AT]->(e:Entity)
RETURN toString(s.on) AS day, s.amount AS amount, s.what AS what, e.name AS at ORDER BY day`,
};

function ready() {
  $("q").disabled = false; $("ask").querySelector("button").disabled = false; $("cypher").disabled = false; $("run").disabled = false;
  for (const e of EXAMPLES) {
    const b = document.createElement("button"); b.type = "button"; b.className = "chip"; b.textContent = e;
    b.onclick = () => { $("q").value = e; show(e); };
    $("examples").append(b);
  }
  // People first, then places and organisations the notes name at least twice.
  const count = (k) => about(k.names).length;
  const shown = [...known.filter((k) => k.type === "PERSON" && count(k) > 0), ...known.filter((k) => k.type !== "PERSON" && count(k) >= 2)]
    .sort((a, b) => count(b) - count(a)).slice(0, 30);
  for (const k of shown) {
    const b = document.createElement("button"); b.type = "button"; b.className = "chip"; b.textContent = k.name; b.dataset.name = k.name;
    b.setAttribute("aria-pressed", "false"); b.onclick = () => showCard(k.name);
    $("people").append(b);
  }
  const sample = (label, query) => {
    const b = document.createElement("button"); b.type = "button"; b.className = "chip"; b.textContent = label;
    b.onclick = () => { $("cypher").value = query; runCypher(); };
    $("samples").append(b);
  };
  for (const [label, query] of Object.entries(SAMPLES)) sample(label, query);
  try { showPatterns(); } catch (e) { $("patterns").textContent = "Couldn't work out the patterns: " + e.message; }
  // Maya's map, drawn here and loaded into the same Relate database (map.js).
  import("./map.js").then(({ loadMap }) => loadMap({ run, sample }))
    .catch((e) => { $("map-status").textContent = "Couldn't load the map: " + e.message; });
  $("ask").onsubmit = (e) => { e.preventDefault(); show($("q").value); };
  $("run").onclick = runCypher;
  // Why Relate: each point's link scrolls to its section (a plain anchor) and, once the graph is loaded, tries it there.
  const chip = (box, label) => [...document.querySelectorAll(`#${box} .chip`)].find((b) => (b.dataset.label || b.textContent) === label);
  for (const a of document.querySelectorAll("#why a[data-ask], #why a[data-person], #why a[data-sample], #why a[data-chip]")) {
    a.addEventListener("click", () => {
      if (a.dataset.ask) { $("q").value = a.dataset.ask; show(a.dataset.ask); }
      if (a.dataset.person) showCard(a.dataset.person);
      if (a.dataset.sample) chip("samples", a.dataset.sample)?.click();
      if (a.dataset.chip) chip("map-chips", a.dataset.chip)?.click();   // the map loads after the graph: until then, it only scrolls
    });
  }
}

function show(question) {
  if (!question.trim()) return;
  try {
    const a = answer(question);
    $("answer-text").textContent = a.text;
    $("answer-cypher").textContent = [...new Set(a.used)].join("\n\n");
  } catch (e) {
    $("answer-text").textContent = "Something went wrong: " + e.message;
    $("answer-cypher").textContent = "";
  }
  $("answer").hidden = false;
}

load().catch((e) => status("Couldn't load: " + e.message));
