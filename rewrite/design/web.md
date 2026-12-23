# The web client

Scala.js with Laminar, MapLibre GL JS vendored and reached through a facade (ADR 0039), canvas markers with DOM
proxies (ADR 0025), served by the server under `/web/`. The page depends on the wire parts' JS rows and `web-kernel`
only: no domain code reaches the browser.

## 1. One request type (G105, G107, W3, W4)

- Every call the page makes is a generated client call of an operation (sttp client derived from the same Tapir
  endpoint), through `web-kernel`'s `Request[I, O]`: newest wins per view, failure and unreachable are states
  (`Loaded.Failed(problems)`, `Loaded.Unreachable`), problems stay typed. No `fetch`, `XMLHttpRequest` or `dom.ajax`
  anywhere else (E-RAWREQ); a failure never decides another request (FailureRequest).
- Authorisation is the same for every request: an HttpOnly session cookie with a CSRF header; the key-required mode no
  longer keeps the key in `localStorage` (G106).
- The page and the server agree on the build id; a mismatch reloads (ADR 0015).
- The cache states needed for offline use (#64: cached, possibly stale, writes refused, drafts kept) are states of the
  same `Request`, so offline mode adds a store, not a second request path.

## 2. Entitlements in types (G72)

`GET /api/session` gives the operations the caller may use. A control that calls an operation with permission `P`
needs `Allowed[P]` evidence, which only the session's `Entitlements` can give: a page that shows a write button to a
reader does not compile. The server still refuses (the G70 matrix proves it).

## 3. Typed state and the DOM boundary (G110, W7)

- The URL hash (open windows, filters) is read and written through typed keys (`WindowKey`, `Route`) and one path
  function per type; no string-keyed state.
- The DOM is reached only through `boundary-dom` (newtype ↔ attribute, property, input) and the map facade;
  the facade (package `com.histmersion.web.kernel.map` of `web-kernel`) is written with typed `js.native` traits and
  no cast (E-CAST has no exception), and is the one web package where a `null` may be met (E-NULL, owner 2026-12-20).
- Markup reaches the DOM only through `HtmlSink` from `Html` values (G96); rendered Markdown is sanitised by an
  allow-list; links have a checked scheme.

## 4. Style (AGENTS.md "Styling lives in CSS")

`style.css` is the only look: states are classes, values from data cross as CSS custom properties, colours are tokens,
every control is `.btn`/`.field`/`.btn-group`/`.toolbar`. In the rewrite the class names and token names are enums and
newtypes in `web-kernel` generated from the stylesheet (a build task parses `style.css` and generates `Css.Class` and
`Css.Token` cases), so a class or token the stylesheet does not define is a compile error, and an unused one fails the
generator's check (replacing today's `StyleLintSuite` and `CssTokensSuite`).

## 5. Performance (owner: "UI must be real-time", G108)

Hover and typing update the panel they change within 100 ms on the live corpus's densities; the budgets
(`budgets-*.mjs`) run in CI on every PR against a restored test corpus, and a budget over its limit fails the job.
Long lists are virtualised (#102), the map's points are tiled and drawn on a canvas.

## 6. As built (M1, the shell)

- `web-kernel` `request`: `Request.of(catalogue, operation, transport)(using Allowed[P])` interprets the operation's
  Tapir endpoint itself (`Encoding`: path, query, body in; body, status, empty out; the error output decoded into
  the wire `Error`), so the page needs no sttp client; `Loaded` is `Idle | Loading | Ready | Failed(Error) | Garbled
  | Unreachable`, the last shown value kept while loading or unreachable; newest wins through `flatMapSwitch`.
  `Fetcher.browser` is the one `fetch` (E-RAWREQ), same-origin credentials; `Fetcher.scripted` for tests.
  `Request.bootstrap` asks the instance reads (`/api/session`, `/api/version`) before any entitlement exists.
- Entitlements: the wire declares each operation's permission (`Requires[P]` on the catalogue's case,
  `api.kernel.operation.Permission` with the grants' names; a surface test holds each handler to its declaration);
  `Entitlements.of(session.permissions).allowed[P]` is the only source of `Allowed[P]`. The instance and settings
  catalogues declare theirs; the personal catalogue's operations need theirs before the page can call them.
- Routing: `route.Addressed[R]` (one path function per type), `route.Router` over the History API. The page's
  `shell.Route`: Explore, Library, Research and Settings with their sections, Setup; every page has a real path, and
  the server answers `index.html` for each (`server/WebPage`, with a `Content-Security-Policy` of `'self'`), the
  assets under `/web/` from the class path.
- CSS: `modules/web-kernel/src/main/css/style.css` is the stylesheet; the build generates `style.Class` and
  `style.Token` from it and fails on an unused or undefined name (E-STYLESHEET); the server serves it and the linked
  page (`main.js`, `fullLinkJS`).
- Markup: `markup.HtmlSink(signal).bound` puts an `Html` value into its element (the one `innerHTML` E-HTML allows,
  in `web-kernel`); an `Html` comes only from `html"…"`, which escapes every text it splices. Web-kernel's and the
  page's suites run on jsdom. Markup from elsewhere (rendered Markdown, an upstream's credit line) becomes an `Html`
  only through `Html.sanitised`, master's allow-list cleaner (wire-kernel, so the server and the page share it): an
  element or attribute outside the list is shown as text or dropped, an address keeps only the schemes `Href` checks
  (web and mail links; web images or an inline base64 raster), a new tab always gets `rel="noopener noreferrer"`;
  `SanitisedPropertySuite` holds it to that over random hostile markup, on the JVM and in JS.
- The build id (master's ADR 0015): the web build writes `web/build-id.txt` (the first 32 hex digits of the SHA-256 of
  the linked modules and the stylesheet); the server fills it into `index.html`'s addresses (`?v=<id>`), answers it in
  `UiConfig.buildId` and stamps every answer with `X-Histmersion-Build`; the page reads its own id from its script's
  address, and `PageBuild` turns an answer of another build into the "Histmersion was updated — reload" prompt, which
  stays once shown. A page or a server without an id compares nothing.
- The session (G106, owner-only until accounts; STATUS.md; ADR 0102): only the key opens one — a page request or
  `POST /session` carrying it sets `histmersion-session` (HttpOnly, SameSite=Strict, `Max-Age` of
  `auth.session-hours`, Secure over https; `server/SessionKey` signs it, with its issue time, under a secret drawn at
  start) naming `Principal.Local`; a keyless request, even from a trusted network or the loopback, is
  `Principal.Anonymous` and holds only the public operations. The page reads the session's token from its
  `<meta name="histmersion-csrf">` and `Fetcher.browser` sends it as `X-Histmersion-Csrf` on every change; `Access`
  refuses a change that carries the cookie without the token (`ForgedRequest`) or a cookie of an earlier run
  (`StaleSession`). `GET /api/session` lists the operation ids the caller may call.
- The key gate: without a session the page is served without one; its `GET /api/session` is refused `KeyRequired`
  (a network that needs the key) or answers `anonymous` (a trusted one), and either way the shell shows `KeyGate`
  in place of the page. The key entered there is posted once
  as `Authorization: Bearer` to `POST /session` (beside the page, not an API operation; a change, so the origin
  check applies), which answers 204 with the session cookie or 403; the page reloads and the server resumes the
  session: a page request with a valid cookie gets its token in the `<meta>` and no new cookie. The key is never
  kept in the browser (master kept it in local storage and sent it with every request).
- Not yet: a `Person` in the session (accounts), the hash state (`WindowKey`: no
  window exists yet: M10 builds it with the first window), offline states, budgets (no browser harness in the build
  yet: M10, with the browser tests at live density).

## 7. The server-rendered pages' classes (lane 1, 2026-12-05; the owner allowed step 4 the same day)

### 7.1 The gap

The `/source` page (M3 S9, `library-surface` `page.SourcePage`) and, later, `/article` (M5) and the item pages are
HTML the server writes with `html"…"`. They link the one stylesheet (`/web/style.css`, `server/ServerPages`) and write
master's classes as literal text: `chip chip-topic`, `src-chips`, `lbl`, `status-badge st-current`, `conf-badge
conf-high`, `finding`, `claim`, `src-ref`, `toggle`, … (32 distinct names, five of them built from a vocabulary:
`chip-<field>`, `st-<status>`, `conf-<confidence>`). Two things are wrong with that today:

1. **Their rules cannot enter `style.css`.** E-STYLESHEET counts a class as used only when a word of a Scala source of
   `modules/web` or `modules/web-kernel` is its case name (`Stylesheet.users`); a page class is named by
   `library-surface` alone, so copying master's `.chip`, `.src-chips`, … rules into the stylesheet fails `web/compile`.
   The page is served on next with the shell's rules only.
2. **Nothing checks the class text the server writes.** A `class="src-chps"` typo, or a class the stylesheet lost,
   renders unstyled with every check green. The same holds for the web's own `cls("…")` with a string (the shell
   writes `cls(Class.Btn.name)`, but nothing requires it).

A third, smaller looseness of today's check: "used" is a word match, so a class is counted as used when its case name
appears anywhere in a web or web-kernel source as an identifier or a string, of any type (a `Route.Panel` case would
count for `.panel` with no `Class.Panel` written anywhere), or in a test.

### 7.2 Proposal: one generated vocabulary, named by every page that writes markup, checked by reference

- **The generated names move to the part both sides already see.** `Stylesheet.generator` writes `Class` and `Token`
  into `wire-kernel` (cross-built, JVM + JS), package `com.histmersion.api.kernel.style`, instead of `web-kernel`.
  `web-kernel`, `web` and every `<area>-surface` that renders a page already depend on `wire-kernel`: no new edge.
- **Markup names a class only through `Class`.** `Html` gains the one way to write the attribute,
  `Html.classes(Class*)` (a splice the interpolator writes as `class="a b"`), and Laminar's `cls` takes `Class` values
  through `web-kernel` (`Classes.of(Class*)`). A class built from a vocabulary is a total match from the enum to its
  case (`Chip.Topic => Class.ChipTopic`, `Status.Current => Class.StCurrent`), so a new enum case without a rule fails
  the match's exhaustiveness and a removed rule fails the reference: both at compile time.
- **A new compile-time rule, E-CLASSTEXT** (enforcement-rules, a tightening): a `class=` with literal text inside an
  `html"…"` literal part, `cls`/`className` applied to a `String`, and a `Class.fromOrdinal`/`valueOf` call are
  refused everywhere. Canaries: one per form.
- **"Used" becomes a reference, not a word.** E-STYLESHEET's unused check reads the generated cases referenced by
  **main** code of any part (the compiler plugin records each `Class`/`Token` case a compilation unit selects into the
  part's `target/…/histmersion/style-uses.txt`; the build check takes the union over the parts that depend on
  `wire-kernel` and compares it with `style.css`). A matching word, a string, a test or a case name of
  another type no longer counts. Tokens keep their second way to be used, a `var()` in the stylesheet itself.
- **Hook classes** master's page writes without a rule (`src-summary`, `src-body`, `conf-text`, `match-nav`,
  `next-match`) are not styling and have no `Class` case: they leave the markup at step 4 (next has no page script
  that reads them; M10's script finds its elements by `data-` attributes), a `migration.md` §6 line. Every other
  class the page writes has a rule in master's `style.css`, copied with it, so S9's byte equality holds but for those
  five.

What stays as strict as today: a class or token the stylesheet defines and no main code names fails the build; a
`var()` naming no token fails; two names one case stands for fail; the canary that adds an unused class still fails.
What becomes stricter: every class written into markup, on the server or in the page, is a case of the stylesheet
(today: unchecked), and use is a compiled reference (today: a word anywhere in two modules).

### 7.3 Why it needs the owner

The proposal widens **who may use** a class: a class whose only reference is in `library-surface` passes the new check
and fails today's (`Stylesheet.users` reads `web` and `web-kernel` only). `integrity-base-rules` runs the base
branch's E-STYLESHEET against the pull request's code, so the first pull request that adds a page-only rule to
`style.css` fails it, as it must for anything a base rule refuses. Under `AGENTS.md` ("a rule can be added or
tightened, never removed or loosened") that is the owner's call, even though no class becomes unchecked. The parts
that need no decision can land first, as enforcement-only pull requests that pass both integrity jobs:

1. the generator writes both packages (`web-kernel`'s and `wire-kernel`'s), the check unchanged;
2. E-CLASSTEXT with its canaries, the shell's `cls` moved to `Class` values (the server pages keep their literal
   classes until step 4, so E-CLASSTEXT covers `web` and `web-kernel` first and the surfaces with step 4);
3. the reference-based "used" alongside the word match (both must hold: stricter than either).

The owner's step (allowed on 2026-12-05: "Allow it"): 4. `Stylesheet.users` replaced by the referenced cases over
every part that sees `wire-kernel`,
E-CLASSTEXT extended to the surfaces, `web-kernel`'s copy of the generated enums removed, master's page rules copied
into `style.css`, `SourcePage` writing `Class` values (`PagesOracleSuite` and §6 of `../m3/acceptance.md` re-run: the
bytes stay master's).

### 7.4 Landing under the integrity checks

The owner approved counting compiled references, including server pages. The enforcement edge lands first without
changing markup or CSS: the generator keeps `web.kernel.style` for existing callers and also writes
`api.kernel.style` into both wire kernels; `web/compile` compiles the architecture closure of parts that see the wire
kernel and reads their main class files. Either the existing source-word match or a compiled reference counts as a
use, and the unused-class canary must still fail. The generated enums' own references do not count.

The following code change adopts the wire vocabulary in the web shell and server pages, removes the duplicate web
vocabulary and the source-word match, and adds E-CLASSTEXT with its canaries. Its base already admits compiled uses,
so both parts must pass the unmodified integrity checks. No integrity exception is needed.

In the final code, `web-kernel`'s `markup.Classes` (`of`, `when`, `bound`) is the one place Laminar's class key is named;
`StyleUses` reads the constant pools of every part seeing the wire kernel (a field or method reference to a generated
case is a use); E-CLASSTEXT covers all main code;
`Html.classes(Class*)` splices the attribute; `SourcePage` and `ServerPages` write only `Class` cases, the status and
the confidence through total matches; the hook classes leave the markup (`../migration.md` §6, ten of them where §7.2
counted five: the chip fields and `claim` have no rule in master's stylesheet either); master's rules for the rest
are in `style.css` with next's token names.

Rejected: a second stylesheet for the server pages with its own generator (two looks, two token sets, against §4's
"the only look"); listing `library-surface` in `Stylesheet.users` (the same widening as step 4 with the word match's
looseness kept, and one more list to extend per area); naming the page classes from the web's sources to make them
"used" (a fake use the check cannot tell from a real one).
