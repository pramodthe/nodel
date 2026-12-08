# Your memory on your laptop

Nodel keeps your memory in one **Relate by Neo4j** graph file on the phone. **You → Export my memory** writes a copy
(`nodel-memory-YYYY-MM-DD.rl`) and hands it to the Android share sheet: save it to Files or Drive, send it with
Quick Share, or email it to yourself. Nodel uploads nothing; you choose where the file goes.

The file is an ordinary Relate database, so anything that runs Relate opens it, on any laptop, with no account and no
server.

## What's in the file

Two choices on export:

- **Memories only** (recommended): people, places and things, the facts between them, your preferences, and the short
  quote from your note behind each fact. Your notes' full text is not in the file.
- **Everything**: the same, plus every note in full. Anyone who gets the file can read them.

Either way the file is written fresh, with only what is in memory now: notes you deleted from Nodel are not hiding in
it. Indexes are not included; the file is for reading.

| Label | What it is |
|---|---|
| `Entity` | A person, place, organisation or thing (`name`, `type` such as `PERSON`, `aliases`); `user` is you |
| `Fact` | One fact: `(subject:Entity)-[:SUBJECT_OF]->(f:Fact {type})-[:OBJECT]->(object:Entity)`, with `valid_from`, and `valid_until` once it ended |
| `Message` | A part of a note, or a chat turn; `content` only in an "Everything" export |
| `STATES` | `(m:Message)-[:STATES {evidence}]->(f:Fact)`: the exact words that support the fact |
| `SUPERSEDED_BY` | `(old:Fact)-[:SUPERSEDED_BY]->(new:Fact)`: what changed, kept as history |
| `Source`, `Conversation` | Each note or document, and the chat |
| `Preference` | Your likes, dislikes, needs and habits, with the `evidence` quote |
| `Export` | When the file was made, by which app and model, and whether note text is inside |

## 1. Install Relate (one command)

```bash
curl -sSfL https://relatedb.ai/install.sh | bash      # installs ~/.local/bin/relate (macOS, Linux)
```

## 2. Ask it things in Cypher

```bash
F=nodel-memory-2026-12-06.rl

# When it was exported, and how
relate -d $F "MATCH (x:Export) RETURN x.app, x.exported_at, x.model, x.note_text"

# Who you mention most
relate -d $F "MATCH (e:Entity {type: 'PERSON'})-[r:SUBJECT_OF|OBJECT]-() RETURN e.name, count(r) AS facts ORDER BY facts DESC LIMIT 5"

# What is true now about Tom, with your own words behind each fact
relate -d $F "MATCH (s:Entity)-[:SUBJECT_OF]->(f:Fact)-[:OBJECT]->(o:Entity)
  WHERE f.valid_until IS NULL AND (s.name = 'Tom' OR o.name = 'Tom')
  MATCH (:Message)-[st:STATES]->(f) RETURN s.name, f.type, o.name, st.evidence"

# What changed, and when
relate -d $F "MATCH (old:Fact)-[:SUPERSEDED_BY]->(new:Fact),
  (s)-[:SUBJECT_OF]->(old)-[:OBJECT]->(o), (s2)-[:SUBJECT_OF]->(new)-[:OBJECT]->(o2)
  RETURN s.name + ' ' + old.type + ' ' + o.name AS was, s2.name + ' ' + new.type + ' ' + o2.name AS now, new.valid_from"

# Your current preferences
relate -d $F "MATCH (p:Preference) WHERE p.valid_until IS NULL RETURN p.category, p.preference, p.evidence"
```

## 3. Let an assistant read it (read-only, offline)

Relate ships an MCP server. With `--read-only` it offers two tools, `get_schema` and `read_cypher`, and refuses
anything that would change the file ("Only MATCH queries are allowed"). For Claude Desktop, add this to its config
(`~/Library/Application Support/Claude/claude_desktop_config.json` on macOS), with absolute paths:

```json
{
  "mcpServers": {
    "nodel-memory": {
      "command": "/Users/YOU/.local/bin/relate",
      "args": ["serve", "--mcp", "stdio", "--read-only", "-d", "/Users/YOU/Documents/nodel-memory-2026-12-06.rl"],
      "env": { "RELATE_TELEMETRY": "off" }
    }
  }
}
```

Restart Claude Desktop, then ask, for example:

- "Using nodel-memory, who is Tom and how do I know him? Quote my own words."
- "What changed in my life this autumn, according to my memory?"
- "What are my food and transport preferences?"

The assistant sees only what is in the file, and the file never changes.

## Honest limits

- The memory is only as good as what was learned from your notes on the phone, by a small model: some facts are
  wrong or oddly worded, and each one's quote lets you check.
- What is in the file is what you chose in the export sheet: memory's people, places and facts, and each agent's part you
  left switched on (Health, Money, Plans, Actions; Personal details, with passwords, codes and ID numbers, only if you
  switched it on). The file's `Export` node lists the parts in it (`parts`) and those left out (`left_out`).
- An "Everything" export holds your notes in full: treat the file like the notes themselves. It also carries every
  note's vectors, and making it takes about 20 minutes on the phone for Maya's 63 notes ("Memories only": seconds).
- Nodel's memory is written by Relate 1.6.0 (since 9 December 2026), and older versions can't open it ("unsupported
  snapshot version 9"): use `relate` 1.6.0 or newer (`relate --version`; `relate upgrade` updates it). Tested with
  Relate 1.6.0 on macOS against the phone's memory (relate-memory 0.2.0, Relate 1.6.0 on the phone).
