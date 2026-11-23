# Your brain on your laptop

Brain2 keeps your memory graph in one **Relate by Neo4j** file on the phone. **You → Export my brain** copies
that file (`brain2-YYYY-MM-DD.rl`) and hands it to the Android share sheet: save it to Files, Drive or Quick Share,
or email it to yourself. Nothing is uploaded by the app; you choose where the file goes.

The file is an ordinary Relate database, so anything that runs Relate can open it, on any laptop, with no account
and no server.

## 1. Install Relate (one command)

```bash
curl -sSfL https://relatedb.ai/install.sh | bash      # installs ~/.local/bin/relate (macOS, Linux)
```

## 2. Look around

```bash
relate -d brain2-2026-11-23.rl "MATCH (b:Brain2) RETURN b.exported_at, b.ontology, b.note_text"
relate -d brain2-2026-11-23.rl "MATCH (p:Person)-[r]-(q:Person) RETURN p.name, type(r), r.qualifier, q.name, r.quote"
relate -d brain2-2026-11-23.rl "MATCH (f:Fact {type: 'Decision'})-[:INVOLVES]->(e) RETURN f.summary, f.quote, collect(e.name)"
```

What's inside (the Brain2 Life Ontology, `docs/ontology.md`):

| Label | What it is |
|---|---|
| `Entity` + one of `Person`, `Organization`, `Place`, `Project`, `HealthItem`, `Topic`, `Thing` | Who and what your notes mention |
| `Fact` | A memory: `type` (Event, Decision, Commitment, Purchase…), `summary`, your exact `quote`, `valid_from` / `valid_to` |
| `Note` | The note a memory came from: `date`, `kind`, plus `text` if you exported with note text |
| `FAMILY_OF`, `FRIEND_OF`, `WORKS_AT`, `LIVES_IN`… | Typed relationships, each with the `quote` that supports it |
| `INVOLVES`, `IN_NOTE`, `LINK {kind: because / led_to / fulfils / supersedes}` | How memories connect to people, notes and each other |
| `Brain2` | When the file was exported, which ontology and extraction versions, and whether note text is inside |

## 3. Let Claude Desktop read it (read-only, offline)

Relate ships an MCP server. With `--read-only` it exposes only `get_schema` and `read_cypher`: the assistant can
read your brain but cannot change it, and the database is never opened for writing.

Add this to Claude Desktop's config (`~/Library/Application Support/Claude/claude_desktop_config.json` on macOS),
with absolute paths:

```json
{
  "mcpServers": {
    "brain2": {
      "command": "/Users/YOU/.local/bin/relate",
      "args": ["serve", "--mcp", "stdio", "--read-only", "-d", "/Users/YOU/Documents/brain2-2026-11-23.rl"],
      "env": { "RELATE_TELEMETRY": "off" }
    }
  }
}
```

Restart Claude Desktop, then ask things like:

- "Using brain2, who is Rosa and how do I know her?"
- "What did I promise people this month, and which of those did I keep?"
- "Why did I turn down the Leeds job? Quote my own words."

The same command works with any MCP client (Claude Code, Cursor, Codex…).

## Privacy notes

- The exported file contains your memory graph: names, relationships, memories and the exact quotes they rest on.
  Treat it like your diary. With "include note text" it also holds every note in full.
- Read-only MCP lets an assistant *read* the file. What that assistant does with what it reads (for example, a
  cloud model) is up to the assistant you connect; Brain2's redaction does not apply outside the phone.
- To remove an export from the phone, use **Delete everything**, or delete the copy wherever you saved it.
