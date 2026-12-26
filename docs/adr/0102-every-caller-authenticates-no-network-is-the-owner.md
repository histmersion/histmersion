# 0102. Every caller authenticates: no network is the owner

- Status: accepted
- Date: 2026-12-23

## Context

The security review of `next` (finding M2) found that every request from a trusted network (the
loopback by default) was admitted as `Principal.Local` with the `trusted-as` role, `["*"]`, and no
credential. Any local process, any other user of the machine, a browser extension or an agent step
that can fetch loopback URLs could therefore read and change everything, past the run tokens' scopes.
The owner decided on 2026-12-23:

1. MCP and REST need authentication for everything that is not public; a caller gets exactly the
   permissions of its key's owner (or its run's), and only explicitly public operations work without a
   credential.
2. A token is required on the loopback too. The CLI and the generated MCP configuration carry the key;
   the first start creates the owner key.

## Decision

- `Access.admit` no longer turns a network into a principal. A request with the API key (or a session
  the key opened) is `Keyed`/`Sessioned` and acts as `Principal.Local` with the `trusted-as` role, which
  is now "the role the key holds". A keyless request from a trusted network is `Anonymous` and acts as
  `Principal.Anonymous`; from an authenticated network it is refused (`KeyRequired`). A request with no
  `Host` header is refused (`MissingHost`).
- The `anonymous` role is the list of public operations. `Roles.of` refuses an `anonymous` role holding
  anything outside `Roles.public` (`instance.read`) or `"*"` (`NotPublic`), and any role other than the
  key's naming `settings.admin` (`AdminBeyondKey`). The bundled `anonymous` drops `research.read`.
  `instance.read` was narrowed to facts about the instance that any visitor may see: version, health,
  session, the web page's configuration, the command list, the data credits and the base map. About,
  the plugin list, the job list and a job's details moved to `settings.read`.
- A `NotPermitted` refusal of `Principal.Anonymous` is answered as `access`/`KeyRequired`, so the web
  page shows its key gate and a client is told to send the key.
- The owner key: `auth.api-key` (from `HISTMERSION_API_KEY`) when set; otherwise the first line of
  `owner.key` beside the user config file; otherwise the server draws 256 bits from `SecureRandom` on
  its first start and writes them there through `Files.writePrivate` (mode `rw-------`, written to a
  temporary file and moved into place) and logs the path. The CLI reads `HISTMERSION_TOKEN`, then
  `cli.token-file`, then the same `owner.key`. `just mcp-json` writes the key into the git-ignored
  `.mcp.json` files, mode `0600`.
- A second key for assistants (owner decision of 2026-12-23): `mcp.key`, drawn beside `owner.key` on the
  first start (mode `rw-------`). It admits as `Principal.Delegated`, which `ServerPolicy` lends every
  permission of the key's role except `settings.admin`, and which acts for the owner in personal data
  and as a run's starter. It never opens a browser session. `just mcp-json` writes this key (or
  `$HISTMERSION_MCP_TOKEN`) into the generated `.mcp.json`, so a prompt-injected MCP session cannot change
  administrative settings.
- Sessions carry their issue time in the signed cookie and expire after `auth.session-hours` (168 by
  default; the cookie's `Max-Age` says the same); a cookie issued more than five minutes in the future
  does not open. The session secret is drawn at every start and the key is read only at start, so a new
  key ends every session.
- A browser session is opened only by the key (`POST /session`, or a page request carrying it); the
  page no longer issues a session to a keyless request.
- Settings that run programs, open the network, hold secrets or decide who is let in (review finding H1)
  need `settings.admin` besides `settings.write`: `Setting.Key.reach` classifies a key as
  `Administrative` by its block (`auth`, `people`, `db`, `runtime`, `plugins`, `plugin-host`,
  `server.host`, `server.public-url`, `agents.system-roles`, `agents.runtimes`) or its leaf (one holding
  `command`, `args`, `home`, `url`, `dir`, `path`, `bin`, `exec`, `key`, `token`, `password`, `secret`,
  `curl`). `SettingsHandlers` lends `settings.admin` for such a write and `SettingsControllers.write`
  refuses one without it (`Write.Problem.Administrative`), so the evidence, not a flag, decides. Only the
  key's role may hold the permission (`Roles.of`); the bundled owner holds `"*"`.
- `ServerAuthentication` is a trait built by the composition root (`ServerAuthentication(access,
  sessions)`). The server's test composition wraps it so that its trusted networks keep acting as the
  configured role, which the suites written before this decision rely on; production code has no such
  path.

## Consequences

- Every client must be given the key once. The generated runtime trees for interactive agent sessions
  (`RuntimeTrees`) do not yet put it in their MCP configuration: their output is frozen by the M9
  oracle and changes with its next re-freeze; until then the user adds the header (the user guide's
  "Who can reach your server" shows how). Headless agent steps are unaffected: they use run tokens.
- `Principal.Local` now means "the key's owner", not "a local request"; its name is kept to avoid a
  sweep across the stored principals.
- The user guide's "Who can reach your server" and the configuration reference describe the key, the
  public operations and the session lifetime.
