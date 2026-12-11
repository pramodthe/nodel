// Maya's map: OpenStreetMap's streets around her street, exported from Nodel's map on the phone (maya-map.json), drawn
// here from the street graph itself, and loaded into the same Relate database as her memory so Cypher can ask about it.
// Laid out like a maps app, as on the phone: chips find restaurants, cafés, pharmacies… around the middle of the map
// with a Cypher query on Relate's point index, the places found are numbered pins and a row of cards, and Walk draws
// the way there. Walks are worked out in the browser as on the phone: the shortest way along the streets by length.

const PACE = 80; // metres a minute on foot (4.8 km/h)
const MAJOR = new Set(["motorway", "trunk", "primary", "secondary", "motorway_link", "trunk_link", "primary_link", "secondary_link"]);
const PATHS = new Set(["footway", "path", "cycleway", "steps", "pedestrian", "track", "bridleway"]);

// The chips, and each kind's look (as PlaceKinds.kt on the phone): label, OpenStreetMap's kinds, the theme colour
// (a CSS variable of style.css: amber food, red health, the accent for shops, green) and its sign.
const ICON = (d) => `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${d}</svg>`;
const SIGNS = {
  restaurant: ICON('<path d="M7 3v8M4.5 3v5a2.5 2.5 0 0 0 5 0V3M7 11v10M17 3c-2 1.5-3 4-3 7h3zM17 10v11"/>'),
  cafe: ICON('<path d="M5 8h11v5a5 5 0 0 1-5 5h-1a5 5 0 0 1-5-5zM16 9h1.5a2.5 2.5 0 0 1 0 5H16M5 21h11"/>'),
  pharmacy: ICON('<rect x="4" y="4" width="16" height="16" rx="3"/><path d="M12 8v8M8 12h8"/>'),
  shop: ICON('<path d="M4 5h2l2 10h9l2-7H7.2"/><circle cx="9.5" cy="19" r="1.3"/><circle cx="16.5" cy="19" r="1.3"/>'),
  pub: ICON('<path d="M6 4h12l-1.5 9a4.5 4.5 0 0 1-9 0zM12 17.5V21M8.5 21h7M6.6 8h10.8"/>'),
  gp: ICON('<path d="M6 3v6a4 4 0 0 0 8 0V3M10 13v2a5 5 0 0 0 10 0v-1"/><circle cx="20" cy="12" r="2"/>'),
  park: ICON('<path d="M12 3a5 5 0 0 1 4 8 4 4 0 0 1-2.5 7h-3A4 4 0 0 1 8 11a5 5 0 0 1 4-8zM12 12v9"/>'),
};
const CHIPS = [
  ["Restaurants", ["restaurant"], "--amber", SIGNS.restaurant], ["Cafés", ["cafe"], "--amber", SIGNS.cafe],
  ["Pharmacies", ["pharmacy", "chemist"], "--danger", SIGNS.pharmacy], ["Food shops", ["supermarket", "convenience"], "--link", SIGNS.shop],
  ["Pubs", ["pub"], "--amber", SIGNS.pub], ["GPs", ["doctors"], "--danger", SIGNS.gp], ["Parks", ["park"], "--ok", SIGNS.park],
];
const KIND_NAME = { restaurant: "Restaurant", cafe: "Café", pharmacy: "Pharmacy", chemist: "Chemist", supermarket: "Supermarket",
  convenience: "Corner shop", pub: "Pub", doctors: "GP surgery", park: "Park" };

// Google's encoded polyline (5 decimals) to [lat, lon, lat, lon, ...].
function decode(s) {
  const out = []; let i = 0, lat = 0, lon = 0;
  const next = () => { let r = 0, sh = 0, b; do { b = s.charCodeAt(i++) - 63; r |= (b & 0x1f) << sh; sh += 5; } while (b >= 0x20); return r & 1 ? ~(r >> 1) : r >> 1; };
  while (i < s.length) { lat += next(); lon += next(); out.push(lat / 1e5, lon / 1e5); }
  return out;
}
function metres(a, b, c, d) {
  const r = Math.PI / 180, dl = (c - a) * r, dn = (d - b) * r;
  const h = Math.sin(dl / 2) ** 2 + Math.cos(a * r) * Math.cos(c * r) * Math.sin(dn / 2) ** 2;
  return 2 * 6371008.8 * Math.asin(Math.sqrt(h));
}
export const distance = (m) => (m < 1000 ? `${Math.max(10, Math.floor(m / 10) * 10)} m` : `${(m / 1000).toFixed(1)} km`);
export function minutes(m) {
  const t = Math.max(1, Math.round(m / PACE));
  if (t === 1) return "a minute";
  if (t < 60) return `${t} minutes`;
  const h = Math.floor(t / 60), r = t % 60;
  return `${h === 1 ? "1 hour" : `${h} hours`}${r ? ` ${r} minutes` : ""}`;
}
// ---- Opening hours: OpenStreetMap's, read as the app reads them (maps/OpeningHours.kt) ----
// Days, times, past midnight, "off", "24/7", a later rule replacing an earlier one; holiday rules left out. Null when the
// hours use anything else (months, dates, sunrise…).
const WEEKDAYS = ["mo", "tu", "we", "th", "fr", "sa", "su"];
const DAY_PART = /^(?:mo|tu|we|th|fr|sa|su)(?:-(?:mo|tu|we|th|fr|sa|su))?(?:,(?:mo|tu|we|th|fr|sa|su)(?:-(?:mo|tu|we|th|fr|sa|su))?)*$/;
function weekOf(hours) {
  const text = hours.trim().toLowerCase().replaceAll("||", ";");
  if (!text) return null;
  const whole = [[0, 1440]];
  if (text === "24/7") return WEEKDAYS.map(() => whole);
  const week = WEEKDAYS.map(() => []);
  for (const raw of text.split(";").map((r) => r.trim()).filter(Boolean)) {
    if (/^(?:ph|sh)\b/.test(raw)) continue;
    const parts = raw.replace(/\s*,\s*/g, ",").replace(/\s*-\s*/g, "-").replace(/,(?:ph|sh)\b/g, "").replace(/\b(?:ph|sh),/g, "").split(" ").filter(Boolean);
    let days = [0, 1, 2, 3, 4, 5, 6], rest = parts;
    if (parts.length && DAY_PART.test(parts[0])) {
      days = parts[0].split(",").flatMap((part) => {
        const [a, b = a] = part.split("-"), i = WEEKDAYS.indexOf(a), j = WEEKDAYS.indexOf(b), out = [];
        for (let d = i; ; d = (d + 1) % 7) { out.push(d); if (d === j) break; }
        return out;
      });
      rest = parts.slice(1);
    }
    let spans;
    if (!rest.length || (rest.length === 1 && rest[0] === "24/7")) spans = whole;
    else if (rest.length === 1 && (rest[0] === "off" || rest[0] === "closed")) spans = [];
    else if (rest.length === 1) { spans = rest[0].split(",").map(spanOf); if (spans.some((x) => !x)) return null; }
    else return null;
    for (const d of days) week[d] = spans;
  }
  return week;
}
function spanOf(s) {
  const m = /^(\d{1,2}):(\d{2})-(\d{1,2}):(\d{2})\+?$|^(\d{1,2}):(\d{2})\+$/.exec(s);
  if (!m) return null;
  const start = m[1] != null ? +m[1] * 60 + +m[2] : +m[5] * 60 + +m[6];
  let end = m[3] != null ? +m[3] * 60 + +m[4] : 1440;
  if (start > 1440 || end > 1440) return null;
  if (end <= start) end += 1440;
  return [start, end];
}
// Now in Brighton, where the map is: weekday from Monday = 0, and minutes since midnight.
function brightonNow() {
  const p = Object.fromEntries(new Intl.DateTimeFormat("en-GB", { timeZone: "Europe/London", weekday: "short", hour: "2-digit", minute: "2-digit", hourCycle: "h23" })
    .formatToParts(new Date()).map((x) => [x.type, x.value]));
  return { day: ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"].indexOf(p.weekday), min: +p.hour * 60 + +p.minute };
}
/** "Open" or "Closed" now in Brighton by a place's hours; null when it has none, or they can't be read. */
export function openNow(hours, now = brightonNow()) {
  const week = hours ? weekOf(hours) : null;
  if (!week) return null;
  const open = week[now.day].some(([a, b]) => now.min >= a && now.min < b) ||
    week[(now.day + 6) % 7].some(([a, b]) => b > 1440 && now.min + 1440 >= a && now.min + 1440 < b);
  return open ? "Open" : "Closed";
}

const mins = (m) => { const t = Math.max(1, Math.round(m / PACE)); return t < 60 ? `${t} min` : `${Math.floor(t / 60)} h ${t % 60} min`; };
const escape = (s) => String(s).replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[c]));

/**
 * Loads the map, draws it in #map, and loads it into Relate.
 *
 * @param run Runs Cypher on the page's Relate database: (query, params) → rows.
 * @param sample Adds a sample query to the Cypher console: (label, query).
 */
export async function loadMap({ run, sample }) {
  const $ = (id) => document.getElementById(id);
  const m = await (await fetch("maya-map.json")).json();
  const [lat0, lon0] = m.centre, k = Math.cos((lat0 * Math.PI) / 180);
  const X = (lon) => (lon - lon0) * k * 111320, Y = (lat) => -(lat - lat0) * 110574;
  const J = m.junctions, kinds = m.kinds, names = m.names;
  const kindOf = (h) => (MAJOR.has(h) ? 0 : PATHS.has(h) ? 2 : 1);

  // The streets as three paths in metres, built once.
  const paths = [new Path2D(), new Path2D(), new Path2D()];
  const shapes = m.streets.map((s) => decode(s[5]));
  m.streets.forEach((s, i) => {
    const p = paths[kindOf(kinds[s[3]])], pts = shapes[i];
    p.moveTo(X(pts[1]), Y(pts[0]));
    for (let q = 2; q < pts.length; q += 2) p.lineTo(X(pts[q + 1]), Y(pts[q]));
  });
  const pins = m.pins.map((p) => ({ ...p, x: X(p.lon), y: Y(p.lat) }));
  const home = pins.find((p) => p.kind === "home");

  // ---- Walks: Dijkstra over the streets (not motorways), from the 8 junctions within 400 m of the start ----
  const adj = J.map(() => []);
  m.streets.forEach((s, e) => { if (!kinds[s[3]].startsWith("motorway")) { adj[s[0]].push(e); adj[s[1]].push(e); } });
  const near = (la, lo, max) => J.map((j, i) => [i, metres(la, lo, j[0], j[1])]).filter((x) => x[1] <= max).sort((x, y) => x[1] - y[1]).slice(0, 8);
  function search(a) {
    const dist = new Float64Array(J.length).fill(Infinity), via = new Int32Array(J.length).fill(-1);
    const heap = [];
    const push = (d, v) => { heap.push([d, v]); let i = heap.length - 1; while (i > 0) { const p = (i - 1) >> 1; if (heap[p][0] <= heap[i][0]) break; [heap[p], heap[i]] = [heap[i], heap[p]]; i = p; } };
    const pop = () => { const top = heap[0], last = heap.pop(); if (heap.length) { heap[0] = last; let i = 0; for (;;) { const l = 2 * i + 1, r = l + 1; let s = i; if (l < heap.length && heap[l][0] < heap[s][0]) s = l; if (r < heap.length && heap[r][0] < heap[s][0]) s = r; if (s === i) break; [heap[s], heap[i]] = [heap[i], heap[s]]; i = s; } } return top; };
    for (const [s, d] of near(a.lat, a.lon, 400)) if (d < dist[s]) { dist[s] = d; push(d, s); }
    while (heap.length) {
      const [d, u] = pop();
      if (d > dist[u] || d > 6000) continue;
      for (const e of adj[u]) { const s = m.streets[e], v = s[0] === u ? s[1] : s[0], nd = d + s[2]; if (nd < dist[v]) { dist[v] = nd; via[v] = e; push(nd, v); } }
    }
    return { dist, via };
  }
  // The walk to [b] from a search's start: its length, and its line (from b back to the start).
  function walkFrom(sr, a, b) {
    let best = Infinity, end = -1;
    for (const [j, snap] of near(b.lat, b.lon, 300)) if (sr.dist[j] + snap < best) { best = sr.dist[j] + snap; end = j; }
    if (end < 0) return null;
    const line = [b.lat, b.lon]; let v = end;
    while (sr.via[v] >= 0) {
      const e = sr.via[v], s = m.streets[e], pts = shapes[e], forward = s[1] === v;
      for (let q = forward ? pts.length - 2 : 0; forward ? q >= 0 : q < pts.length; q += forward ? -2 : 2) line.push(pts[q], pts[q + 1]);
      v = s[0] === v ? s[1] : s[0];
    }
    line.push(a.lat, a.lon);
    return { metres: best, line };
  }

  // ---- Drawing ----
  const canvas = $("map"), ctx = canvas.getContext("2d");
  let scale = 0, ox = 0, oy = 0, picked = null, route = null, results = null, chosen = null;
  const css = (v) => getComputedStyle(document.documentElement).getPropertyValue(v).trim();
  const colour = { home: "--link", saved: "--violet", person: "--amber", organisation: "--ok" };   // as the phone's map
  const FONT = '"Inter Variable", Inter, system-ui, sans-serif';
  function draw() {
    const dpr = window.devicePixelRatio || 1, w = canvas.clientWidth, h = canvas.clientHeight;
    if (canvas.width !== w * dpr || canvas.height !== h * dpr) { canvas.width = w * dpr; canvas.height = h * dpr; }
    if (!scale) scale = Math.min(w, h) / 2600;
    const cx = w / 2 + ox, cy = h / 2 + oy;
    ctx.setTransform(1, 0, 0, 1, 0, 0); ctx.clearRect(0, 0, canvas.width, canvas.height);
    ctx.setTransform(dpr * scale, 0, 0, dpr * scale, dpr * cx, dpr * cy);
    ctx.lineCap = "round"; ctx.lineJoin = "round";
    const line = (path, colourVar, px, alpha = 1) => { ctx.globalAlpha = alpha; ctx.strokeStyle = colourVar.startsWith("#") ? colourVar : css(colourVar); ctx.lineWidth = px / scale; ctx.stroke(path); };
    if (scale > 0.25) line(paths[2], "--line", 1);
    if (scale > 0.06) line(paths[1], "--line", 2);
    line(paths[0], "--muted", 3.5, 0.55);
    if (route) { const p = new Path2D(); for (let q = 0; q < route.line.length; q += 2) (q ? p.lineTo : p.moveTo).call(p, X(route.line[q + 1]), Y(route.line[q])); line(p, "--link", 5); }
    ctx.globalAlpha = 1;
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    const at = (lat, lon) => [cx + X(lon) * scale, cy + Y(lat) * scale];
    const dot = (x, y, r, fill) => { ctx.beginPath(); ctx.arc(x, y, r + 2, 0, 2 * Math.PI); ctx.fillStyle = "#fff"; ctx.fill(); ctx.beginPath(); ctx.arc(x, y, r, 0, 2 * Math.PI); ctx.fillStyle = fill; ctx.fill(); };
    const taken = [];
    const label = (text, x, y, bold) => {
      ctx.font = `${bold ? 600 : 500} 12px ${FONT}`; ctx.textBaseline = "middle";
      const w2 = ctx.measureText(text).width, box = [x + 10, y - 9, x + 14 + w2, y + 9];
      if (taken.some((t) => !(box[2] < t[0] || box[0] > t[2] || box[3] < t[1] || box[1] > t[3]))) return;
      taken.push(box);
      ctx.fillStyle = css("--card"); ctx.globalAlpha = 0.85; ctx.fillRect(box[0], box[1], box[2] - box[0], box[3] - box[1]); ctx.globalAlpha = 1;
      ctx.fillStyle = css("--text"); ctx.fillText(text, x + 12, y);
    };
    // Maya's own places, home on top.
    const order = [...pins].sort((a, b) => (a.kind === "home") - (b.kind === "home"));
    for (const p of order) { const [x, y] = at(p.lat, p.lon); dot(x, y, 7, css(colour[p.kind] || "--ok")); }
    // The places found, numbered as their cards are; the chosen one red and bigger; where the search was, a small dot.
    if (results) {
      const [ax, ay] = at(results.lat, results.lon); dot(ax, ay, 4, css("--text"));
      results.places.map((p, i) => [p, i]).sort((a, b) => (a[1] === chosen) - (b[1] === chosen)).forEach(([p, i]) => {
        const [x, y] = at(p.lat, p.lon), r = i === chosen ? 13 : 10;
        dot(x, y, r, i === chosen ? css("--danger") : p.colour);
        ctx.font = `600 ${i === chosen ? 12 : 11}px ${FONT}`; ctx.textAlign = "center"; ctx.textBaseline = "middle"; ctx.fillStyle = "#fff";
        ctx.fillText(String(i + 1), x, y + 0.5); ctx.textAlign = "start";
      });
      if (chosen != null) { const p = results.places[chosen]; const [x, y] = at(p.lat, p.lon); label(p.name, x, y, true); }
    }
    if (scale > 0.15 || !results) for (const p of [...order].reverse()) { const [x, y] = at(p.lat, p.lon); label(p.label, x, y); }
  }

  // ---- Moving about: drag, pinch, Ctrl/⌘ + wheel (plain scrolling scrolls the page) ----
  const pointers = new Map();
  let lastPinch = 0, moved = false;
  function zoom(f, px, py) {
    const n = Math.min(8, Math.max(0.02, scale * f)), r = n / scale, w = canvas.clientWidth / 2, h = canvas.clientHeight / 2;
    ox = (ox - (px - w)) * r + (px - w); oy = (oy - (py - h)) * r + (py - h); scale = n; draw();
  }
  const centreOn = (lat, lon) => { ox = -X(lon) * scale; oy = -Y(lat) * scale; draw(); };
  canvas.addEventListener("pointerdown", (e) => { canvas.setPointerCapture(e.pointerId); pointers.set(e.pointerId, [e.offsetX, e.offsetY]); moved = false; });
  canvas.addEventListener("pointermove", (e) => {
    if (!pointers.has(e.pointerId)) return;
    const [px, py] = pointers.get(e.pointerId); pointers.set(e.pointerId, [e.offsetX, e.offsetY]);
    if (pointers.size === 1) { ox += e.offsetX - px; oy += e.offsetY - py; if (Math.abs(e.offsetX - px) + Math.abs(e.offsetY - py) > 2) moved = true; draw(); }
    else if (pointers.size === 2) { const [a, b] = [...pointers.values()], d = Math.hypot(a[0] - b[0], a[1] - b[1]); if (lastPinch) zoom(d / lastPinch, (a[0] + b[0]) / 2, (a[1] + b[1]) / 2); lastPinch = d; moved = true; }
  });
  const up = (e) => { pointers.delete(e.pointerId); if (pointers.size < 2) lastPinch = 0; };
  canvas.addEventListener("pointerup", (e) => { up(e); if (!moved) tap(e.offsetX, e.offsetY); });
  canvas.addEventListener("pointercancel", up);
  canvas.addEventListener("wheel", (e) => { if (!e.ctrlKey && !e.metaKey) return; e.preventDefault(); zoom(Math.exp(-e.deltaY / 300), e.offsetX, e.offsetY); }, { passive: false });
  $("map-in").onclick = () => zoom(1.5, canvas.clientWidth / 2, canvas.clientHeight / 2);
  $("map-out").onclick = () => zoom(1 / 1.5, canvas.clientWidth / 2, canvas.clientHeight / 2);
  $("map-home").onclick = () => { scale = 0; ox = 0; oy = 0; draw(); };
  new ResizeObserver(draw).observe(canvas);

  function tap(x, y) {
    const cx = canvas.clientWidth / 2 + ox, cy = canvas.clientHeight / 2 + oy;
    const d = (p) => Math.hypot(cx + X(p.lon) * scale - x, cy + Y(p.lat) * scale - y);
    const found = results?.places.map((p, i) => [i, d(p)]).filter((h) => h[1] < 24).sort((a, b) => a[1] - b[1])[0];
    if (found) { choose(found[0]); return; }
    const hit = pins.map((p) => [p, d(p)]).filter((h) => h[1] < 24).sort((a, b) => a[1] - b[1])[0];
    picked = hit ? hit[0] : null; card(); draw();
  }

  // ---- One of Maya's places: its card ----
  function card() {
    const el = $("map-card");
    if (!picked) { el.hidden = true; return; }
    const away = home && picked !== home ? metres(home.lat, home.lon, picked.lat, picked.lon) : null;
    const walked = route && route.to === picked ? route : null;
    el.innerHTML = `<h3>${escape(picked.label)}</h3><p class="kind">${escape(picked.why)}</p>` +
      (away != null ? `<p>${distance(away)} from home in a straight line.</p>` : "") +
      (walked ? `<p class="walk">${distance(walked.metres)} on foot from home along the streets, about ${minutes(walked.metres)}. Worked out in your browser.</p>`
        : away != null ? `<button type="button" id="walk">Walk from home</button>` : "");
    el.hidden = false;
    const b = document.getElementById("walk");
    if (b) b.onclick = () => { const r = walkFrom(search(home), home, picked); route = r ? { ...r, to: picked } : null; if (!r) el.insertAdjacentHTML("beforeend", "<p>No way on foot on this map.</p>"); else card(); draw(); };
  }

  // ---- Chips: places of a kind around the middle of the map, by Cypher on Relate's point index ----
  let ready = false;
  function find([label, kindList, hue, sign]) {
    if (!ready) return;
    picked = null; card(); route = null; chosen = null;
    const lat = lat0 - (-oy / scale) / 110574, lon = lon0 + (-ox / scale) / (k * 111320);
    const nearHome = home && metres(lat, lon, home.lat, home.lon) < 200;
    const cypher = `// ${label} within 1.5 km of the middle of the map, through the point index
MATCH (p:Poi) WHERE p.kind IN $kinds
  AND point.distance(p.at, point({latitude: ${lat.toFixed(6)}, longitude: ${lon.toFixed(6)}})) < 1500
RETURN p.name AS name, p.kind AS kind, p.at.latitude AS lat, p.at.longitude AS lon, p.hours AS hours`;
    const t0 = performance.now();
    const rows = run(cypher, { kinds: kindList });
    const ms = Math.round(performance.now() - t0);
    const start = { lat, lon }, sr = search(start), tint = css(hue);
    const places = rows.map((r) => ({ name: r.name, kind: r.kind, lat: r.lat, lon: r.lon, open: openNow(r.hours), colour: tint, sign,
      straight: metres(lat, lon, r.lat, r.lon), walk: walkFrom(sr, start, r)?.metres ?? null }))
      .sort((a, b) => (a.walk ?? a.straight * 1.4) - (b.walk ?? b.straight * 1.4)).slice(0, 8);
    results = { lat, lon, places, title: `${label} near ${nearHome ? "Maya's street" : "the middle of the map"}`, ms, sr };
    document.querySelectorAll("#map-chips .chip").forEach((c) => c.setAttribute("aria-pressed", String(c.dataset.label === label)));
    const far = places.reduce((x, p) => Math.max(x, p.straight), 0);
    if (far) scale = Math.min(canvas.clientWidth, canvas.clientHeight) / (2 * (far + 120));
    centreOn(lat, lon);
    cards();
    $("map-cypher").textContent = cypher.replace("$kinds", JSON.stringify(kindList));
    $("map-cypher-box").hidden = false;
  }
  function choose(i) {
    chosen = i; draw();
    const c = document.querySelector(`#map-results [data-i="${i}"]`);
    document.querySelectorAll("#map-results .place").forEach((e) => e.classList.toggle("on", e === c));
    c?.scrollIntoView({ behavior: "smooth", block: "nearest", inline: "nearest" });
  }
  function cards() {
    const el = $("map-results");
    if (!results.places.length) { el.innerHTML = `<p>No ${results.title.split(" near ")[0].toLowerCase()} within 1.5 km of here on this map.</p>`; el.hidden = false; return; }
    const hours = results.places.some((p) => p.open) ? " Open or closed is now in Brighton, by OpenStreetMap's hours on the map." : "";
    el.innerHTML = `<p class="hint">${escape(results.title)}: ${results.places.length} found by Relate in ${results.ms} ms, nearest walk first.${hours}</p><div class="places">` +
      results.places.map((p, i) => `<div class="place" data-i="${i}" tabindex="0">
        <span class="sign" style="background:${p.colour}1f;color:${p.colour}">${p.sign}</span>
        <span class="text"><strong>${i + 1}. ${escape(p.name)}</strong><span>${KIND_NAME[p.kind] || p.kind} · ${p.walk != null ? `${distance(p.walk)} · ${mins(p.walk)}` : distance(p.straight)}${p.open ? ` · ${p.open}` : ""}</span></span>
        <button type="button" data-walk="${i}">Walk</button><span class="drawn" data-drawn="${i}"></span></div>`).join("") + "</div>";
    el.hidden = false;
    el.querySelectorAll(".place").forEach((c) => {
      c.onclick = (e) => { if (e.target.dataset.walk == null) { const i = Number(c.dataset.i); choose(i); centreOn(results.places[i].lat, results.places[i].lon); } };
      c.onkeydown = (e) => { if (e.key === "Enter") c.click(); };
    });
    el.querySelectorAll("button[data-walk]").forEach((b) => b.onclick = () => {
      const i = Number(b.dataset.walk), p = results.places[i], r = walkFrom(results.sr, results, p);
      route = r ? { ...r, to: null } : null; choose(i); draw();
      el.querySelectorAll(".drawn").forEach((d) => d.textContent = "");
      el.querySelector(`[data-drawn="${i}"]`).textContent = r ? `Walk drawn: ${distance(r.metres)}, about ${minutes(r.metres)}` : "No way on foot on this map.";
    });
  }
  CHIPS.forEach((c) => {
    const b = document.createElement("button"); b.type = "button"; b.className = "chip"; b.dataset.label = c[0];
    b.setAttribute("aria-pressed", "false"); b.innerHTML = `${c[3]}${c[0]}`; b.onclick = () => find(c);
    b.querySelector("svg").style.color = `var(${c[2]})`;
    $("map-chips").append(b);
  });
  draw();

  // ---- The same map in Relate, for Cypher ----
  const t0 = performance.now();
  run("CREATE INDEX junction_id IF NOT EXISTS FOR (j:Junction) ON (j.id)");
  const batches = (list, size, f) => { for (let i = 0; i < list.length; i += size) f(list.slice(i, i + size), i); };
  batches(J, 2000, (rows, i) => run("UNWIND $rows AS r CREATE (:Junction {id: r.i, at: point({latitude: r.la, longitude: r.lo})})",
    { rows: rows.map((j, n) => ({ i: i + n, la: j[0], lo: j[1] })) }));
  batches(m.streets, 2000, (rows) => run("UNWIND $rows AS r MATCH (a:Junction {id: r.a}) MATCH (b:Junction {id: r.b}) " +
    "CREATE (a)-[:STREET {name: r.n, highway: r.h, length_m: r.l}]->(b)",
    { rows: rows.map((s) => ({ a: s[0], b: s[1], l: s[2], h: kinds[s[3]], n: s[4] >= 0 ? names[s[4]] : null })) }));
  // A place's fifth item, when it has one, is its opening hours as OpenStreetMap writes them.
  batches(m.pois, 2000, (rows) => run("UNWIND $rows AS r CREATE (:Poi {name: r.n, kind: r.k, hours: r.h, at: point({latitude: r.la, longitude: r.lo})})",
    { rows: rows.map((p) => ({ n: p[0], k: p[1], la: p[2], lo: p[3], h: p[4] ?? null })) }));
  run("UNWIND $rows AS r CREATE (:MapPin {label: r.label, kind: r.kind, at: point({latitude: r.lat, longitude: r.lon})})", { rows: m.pins });
  run("CREATE POINT INDEX junction_at IF NOT EXISTS FOR (j:Junction) ON (j.at)");
  run("CREATE POINT INDEX poi_at IF NOT EXISTS FOR (p:Poi) ON (p.at)");
  ready = true;
  $("map-status").textContent = `${J.length.toLocaleString("en-GB")} junctions, ${m.streets.length.toLocaleString("en-GB")} stretches of street and ` +
    `${m.pois.length.toLocaleString("en-GB")} named places within ${m.about.match(/\d+ m/)?.[0] ?? "2.5 km"} of Maya's street, in Relate in ${Math.round(performance.now() - t0)} ms.`;

  sample("Pharmacies near Maya's street", `MATCH (h:MapPin {kind: 'home'})
MATCH (p:Poi) WHERE p.kind IN ['pharmacy', 'chemist'] AND point.distance(p.at, h.at) < 800
RETURN p.name AS pharmacy, round(point.distance(p.at, h.at)) AS metres ORDER BY metres`);
  sample("Her places, and the nearest café to each", `MATCH (pin:MapPin)
CALL (pin) { MATCH (c:Poi {kind: 'cafe'}) WITH c, point.distance(c.at, pin.at) AS d ORDER BY d LIMIT 1 RETURN c.name AS cafe, round(d) AS metres }
RETURN pin.label AS place, cafe, metres`);
  sample("Cafés near her street, with their opening hours", `MATCH (h:MapPin {kind: 'home'})
MATCH (p:Poi {kind: 'cafe'}) WHERE p.hours IS NOT NULL AND point.distance(p.at, h.at) < 600
RETURN p.name AS cafe, p.hours AS hours, round(point.distance(p.at, h.at)) AS metres ORDER BY metres LIMIT 10`);
  sample("The longest streets on the map", `MATCH ()-[s:STREET]->() WHERE s.name IS NOT NULL
RETURN s.name AS street, round(sum(s.length_m)) AS metres, count(*) AS stretches ORDER BY metres DESC LIMIT 10`);
}
