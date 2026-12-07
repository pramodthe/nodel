"""A local HTTP service for the extraction benchmark: GLiNER2.5 base finds the entities of a message.

POST /entities {"text": "...", "labels": {"PERSON": "description", ...}, "threshold": 0.5}
→ {"entities": [{"text": "Daniel", "label": "PERSON", "confidence": 0.93}, ...], "ms": 61}
Each sentence is read on its own (long inputs make the model miss spans). 127.0.0.1 only.
"""
import json, re, sys, time
from http.server import BaseHTTPRequestHandler, HTTPServer
from gliner2 import AutoExtractor

MODEL = sys.argv[1] if len(sys.argv) > 1 else "fastino/gliner2.5-base-v1"
model = AutoExtractor.from_pretrained(MODEL, map_location="cpu")


class Handler(BaseHTTPRequestHandler):
    def do_POST(self):
        req = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        t0 = time.time()
        out = []
        for s in [x for x in re.split(r"(?<=[.!?;])\s+|\n+", req["text"]) if x.strip()]:
            r = model.extract_entities(s, req["labels"], include_confidence=True)["entities"]
            for label, spans in r.items():
                out += [{"text": sp["text"], "label": label, "confidence": sp["confidence"]} for sp in spans
                        if sp["confidence"] >= req.get("threshold", 0.5)]
        body = json.dumps({"entities": out, "ms": round(1000 * (time.time() - t0))}).encode()
        self.send_response(200); self.send_header("Content-Type", "application/json"); self.end_headers(); self.wfile.write(body)

    def log_message(self, *a):
        pass


HTTPServer(("127.0.0.1", 9960), Handler).serve_forever()
