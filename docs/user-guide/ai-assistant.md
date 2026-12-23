# Using your AI assistant

An assistant that speaks **MCP** (Model Context Protocol) can search and read your Histmersion
collection. It may also be allowed to change it. MCP connects your assistant to the server;
it does not supply a model or a subscription. This is separate from Histmersion's
[built-in agents](articles/compile-and-review.md), whose next runtime is still being integrated.

## 1. Connect over MCP

Use your server's public address followed by `/mcp`. On your own computer the default is
`http://localhost:8000/mcp`. In a client that accepts an MCP JSON configuration:

```json
{
  "mcpServers": {
    "histmersion": {
      "type": "http",
      "url": "http://localhost:8000/mcp",
      "headers": { "Authorization": "Bearer ${HISTMERSION_MCP_TOKEN}" }
    }
  }
}
```

The server answers MCP only with a key, on your own computer too: without one the assistant sees
just the public tools (version, health, session). Give the assistant its own key, `mcp.key`, which
the server writes beside your settings file on its first start: it may do everything you may do
except change the settings that run programs, open the network or hold secrets. Put it in the
assistant's environment, for example
`export HISTMERSION_MCP_TOKEN="$(cat ~/.config/histmersion/mcp.key)"`, or in the client's secret
storage. For other clients, use their HTTP MCP settings with the same `Authorization: Bearer <key>`
header. Never share a file containing the key. See [Who can reach your server](how-to/access.md).

## 2. What the MCP tools cover

Ask the connected server for its tool list. It depends on that server's operations and
permissions; master's fixed count of 73 tools does not describe next. The
[MCP reference](reference/mcp-tools.md) awaits registry generation.

Before allowing writes, check which tools your assistant can call. Ask it to read the source
and matching passages, cite what it used, and show a proposed change before saving it. Keep
backups before bulk edits. Models can misread, omit disagreement or invent support; read
[Responsible use](responsible-use.md).

### Good practice for an assistant

1. Read the stored source and its passages. Do not answer collection questions from memory.
2. Take dates from recorded fields. BCE years are negative; there is no year zero.
3. Use a patch for selected fields. A put replaces a record; preserve revision checks.
4. Read the available tags and places before choosing filters.
5. Treat an empty disagreement result as “nothing recorded”, not agreement.
6. Cite `[[citekey]]` and record where each claim came from.
7. Fetch only legal copies and respect each provider's terms.

## 3. Skills and the Claude Code plugin

Skills are instructions for a workflow. The retained [skills reference](reference/skills.md)
describes master's research workflows. Their next packaging and generated role/tool tables are
still being reconciled with the final automation runtime. Do not assume master's `just plugin`
or `histmersion agent generate` commands exist in this checkout.

## 4. Or let it use the command line

An assistant with shell access can use the `histmersion` HTTP client, with the same server
permissions. Inspect commands before using them:

```bash
histmersion --help
histmersion search --help
histmersion get --help
```

`--server <url>` selects a server; `HISTMERSION_SERVER_URL` sets the default. For authentication,
the client uses `HISTMERSION_TOKEN`, otherwise the first nonempty line of `cli.token-file`
(`HISTMERSION_TOKEN_FILE`). A missing configured token file is reported. Keep tokens out of
shared scripts and documents. See [Command line](reference/cli.md).
