// Maya's map: OpenStreetMap's streets around her street, exported from Nodel's map on the phone (maya-map.json), drawn
// here from the street graph itself, and loaded into the same Relate database as her memory so Cypher can ask about it.
// Walks are worked out in the browser as on the phone: the shortest way along the streets by length (Dijkstra).

const PACE = 80; // metres a minute on foot (4.8 km/h)
const MAJOR = new Set(["motorway", "trunk", "primary", "secondary", "motorway_link", "trunk_link", "primary_link", "secondary_link"]);
const PATHS = new Set(["footway", "path", "cycleway", "steps", "pedestrian", "track", "bridleway"]);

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

  // ---- Walks: Dijkstra over the streets (not motorways), from the 8 junctions within 400 m of each end ----
  const adj = J.map(() => []);
  m.streets.forEach((s, e) => { if (!kinds[s[3]].startsWith("motorway")) { adj[s[0]].push(e); adj[s[1]].push(e); } });
  function walk(a, b) {
    const near = (la, lo) => J.map((j, i) => [i, metres(la, lo, j[0], j[1])]).filter((x) => x[1] <= 400).sort((x, y) => x[1] - y[1]).slice(0, 8);
    const starts = near(a.lat, a.lon), ends = new Map(near(b.lat, b.lon));
    if (!starts.length || !ends.size) return null;
    const dist = new Float64Array(J.length).fill(Infinity), via = new Int32Array(J.length).fill(-1);
    const heap = []; // [distance, junction], a binary heap
    const push = (d, v) => { heap.push([d, v]); let i = heap.length - 1; while (i > 0) { const p = (i - 1) >> 1; if (heap[p][0] <= heap[i][0]) break; [heap[p], heap[i]] = [heap[i], heap[p]]; i = p; } };
    const pop = () => { const top = heap[0], last = heap.pop(); if (heap.length) { heap[0] = last; let i = 0; for (;;) { const l = 2 * i + 1, r = l + 1; let s = i; if (l < heap.length && heap[l][0] < heap[s][0]) s = l; if (r < heap.length && heap[r][0] < heap[s][0]) s = r; if (s === i) break; [heap[s], heap[i]] = [heap[i], heap[s]]; i = s; } } return top; };
    for (const [s, d] of starts) if (d < dist[s]) { dist[s] = d; push(d, s); }
    let best = Infinity, end = -1;
    while (heap.length) {
      const [d, u] = pop();
      if (d > dist[u]) continue;
      if (d >= best) break;
      if (ends.has(u) && d + ends.get(u) < best) { best = d + ends.get(u); end = u; }
      for (const e of adj[u]) {
        const s = m.streets[e], v = s[0] === u ? s[1] : s[0], nd = d + s[2];
        if (nd < dist[v]) { dist[v] = nd; via[v] = e; push(nd, v); }
      }
    }
    if (end < 0) return null;
    const line = [b.lat, b.lon]; let v = end;
    while (via[v] >= 0) { const e = via[v], s = m.streets[e], pts = shapes[e]; const forward = s[1] === v; // came along it from s[0] to v
      for (let q = forward ? pts.length - 2 : 0; forward ? q >= 0 : q < pts.length; q += forward ? -2 : 2) line.push(pts[q], pts[q + 1]);
      v = s[0] === v ? s[1] : s[0]; }
    line.push(a.lat, a.lon);
    return { metres: best, line };
  }

  // ---- Drawing ----
  const canvas = $("map"), ctx = canvas.getContext("2d");
  let scale = 0, ox = 0, oy = 0, picked = null, route = null;
  const css = (v) => getComputedStyle(document.documentElement).getPropertyValue(v).trim();
  const colour = { home: "--accent", saved: "--warn", organisation: "--ok", person: "--muted" };
  function draw() {
    const dpr = window.devicePixelRatio || 1, w = canvas.clientWidth, h = canvas.clientHeight;
    if (canvas.width !== w * dpr || canvas.height !== h * dpr) { canvas.width = w * dpr; canvas.height = h * dpr; }
    if (!scale) scale = Math.min(w, h) / 2600;
    const cx = w / 2 + ox, cy = h / 2 + oy;
    ctx.setTransform(1, 0, 0, 1, 0, 0); ctx.clearRect(0, 0, canvas.width, canvas.height);
    ctx.setTransform(dpr * scale, 0, 0, dpr * scale, dpr * cx, dpr * cy);
    ctx.lineCap = "round"; ctx.lineJoin = "round";
    const line = (path, colourVar, px, alpha = 1) => { ctx.globalAlpha = alpha; ctx.strokeStyle = css(colourVar); ctx.lineWidth = px / scale; ctx.stroke(path); };
    if (scale > 0.25) line(paths[2], "--line", 1);
    if (scale > 0.06) line(paths[1], "--line", 2);
    line(paths[0], "--muted", 3.5, 0.55);
    if (route) { const p = new Path2D(); for (let q = 0; q < route.line.length; q += 2) (q ? p.lineTo : p.moveTo).call(p, X(route.line[q + 1]), Y(route.line[q])); line(p, "--accent", 5); }
    ctx.globalAlpha = 1;
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    const taken = [];
    const order = [...pins].sort((a, b) => (a.kind === "home") - (b.kind === "home"));
    for (const p of order) {
      const x = cx + p.x * scale, y = cy + p.y * scale;
      ctx.beginPath(); ctx.arc(x, y, 9, 0, 2 * Math.PI); ctx.fillStyle = "#fff"; ctx.fill();
      ctx.beginPath(); ctx.arc(x, y, 7, 0, 2 * Math.PI); ctx.fillStyle = css(colour[p.kind] || "--muted"); ctx.fill();
    }
    ctx.font = "500 12px system-ui, sans-serif"; ctx.textBaseline = "middle";
    for (const p of order.reverse()) {
      const x = cx + p.x * scale + 12, y = cy + p.y * scale, w2 = ctx.measureText(p.label).width;
      const box = [x - 2, y - 9, x + w2 + 2, y + 9];
      if (taken.some((t) => !(box[2] < t[0] || box[0] > t[2] || box[3] < t[1] || box[1] > t[3]))) continue;
      taken.push(box);
      ctx.fillStyle = css("--card"); ctx.globalAlpha = 0.85; ctx.fillRect(box[0], box[1], box[2] - box[0], box[3] - box[1]); ctx.globalAlpha = 1;
      ctx.fillStyle = css("--text"); ctx.fillText(p.label, x, y);
    }
  }

  // ---- Moving about: drag, pinch, Ctrl/⌘ + wheel (plain scrolling scrolls the page) ----
  const pointers = new Map();
  let lastPinch = 0, moved = false;
  function zoom(f, px, py) {
    const n = Math.min(8, Math.max(0.02, scale * f)), r = n / scale, w = canvas.clientWidth / 2, h = canvas.clientHeight / 2;
    ox = (ox - (px - w)) * r + (px - w); oy = (oy - (py - h)) * r + (py - h); scale = n; draw();
  }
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

  // ---- A place's card ----
  function tap(x, y) {
    const cx = canvas.clientWidth / 2 + ox, cy = canvas.clientHeight / 2 + oy;
    const hit = pins.map((p) => [p, Math.hypot(cx + p.x * scale - x, cy + p.y * scale - y)]).filter((h) => h[1] < 24).sort((a, b) => a[1] - b[1])[0];
    picked = hit ? hit[0] : null; card(); draw();
  }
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
    if (b) b.onclick = () => {
      const r = walk(home, picked);
      route = r ? { ...r, to: picked } : null;
      if (!r) el.insertAdjacentHTML("beforeend", "<p>No way on foot on this map.</p>"); else card();
      draw();
    };
  }
  const escape = (s) => String(s).replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[c]));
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
  batches(m.pois, 2000, (rows) => run("UNWIND $rows AS r CREATE (:Poi {name: r.n, kind: r.k, at: point({latitude: r.la, longitude: r.lo})})",
    { rows: rows.map((p) => ({ n: p[0], k: p[1], la: p[2], lo: p[3] })) }));
  run("UNWIND $rows AS r CREATE (:MapPin {label: r.label, kind: r.kind, at: point({latitude: r.lat, longitude: r.lon})})", { rows: m.pins });
  run("CREATE POINT INDEX junction_at IF NOT EXISTS FOR (j:Junction) ON (j.at)");
  run("CREATE POINT INDEX poi_at IF NOT EXISTS FOR (p:Poi) ON (p.at)");
  $("map-status").textContent = `${J.length.toLocaleString("en-GB")} junctions, ${m.streets.length.toLocaleString("en-GB")} stretches of street and ` +
    `${m.pois.length.toLocaleString("en-GB")} named places within ${m.about.match(/\d+ m/)?.[0] ?? "2.5 km"} of Maya's street, in Relate in ${Math.round(performance.now() - t0)} ms.`;

  sample("Pharmacies near Maya's street", `MATCH (h:MapPin {kind: 'home'})
MATCH (p:Poi) WHERE p.kind IN ['pharmacy', 'chemist'] AND point.distance(p.at, h.at) < 800
RETURN p.name AS pharmacy, round(point.distance(p.at, h.at)) AS metres ORDER BY metres`);
  sample("Her places, and the nearest café to each", `MATCH (pin:MapPin)
CALL (pin) { MATCH (c:Poi {kind: 'cafe'}) WITH c, point.distance(c.at, pin.at) AS d ORDER BY d LIMIT 1 RETURN c.name AS cafe, round(d) AS metres }
RETURN pin.label AS place, cafe, metres`);
  sample("The longest streets on the map", `MATCH ()-[s:STREET]->() WHERE s.name IS NOT NULL
RETURN s.name AS street, round(sum(s.length_m)) AS metres, count(*) AS stretches ORDER BY metres DESC LIMIT 10`);
}
