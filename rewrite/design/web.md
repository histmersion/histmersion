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
  `asInstanceOf` and `js.Dynamic` only in the facade (E-CAST).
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
- The session (G106, owner-only until accounts; STATUS.md): opening the page from a trusted network or with the key
  sets `histmersion-session` (HttpOnly, SameSite=Strict, Secure over https; `server/SessionKey` signs it with a
  secret drawn at start) naming `Principal.Local`; the page reads the session's token from its
  `<meta name="histmersion-csrf">` and `Fetcher.browser` sends it as `X-Histmersion-Csrf` on every change; `Access`
  refuses a change that carries the cookie without the token (`ForgedRequest`) or a cookie of an earlier run
  (`StaleSession`). `GET /api/session` lists the operation ids the caller may call.
- The key gate: on a network that needs the key the page is served without a session, its `GET /api/session` is
  refused `KeyRequired`, and the shell shows `KeyGate` in place of the page. The key entered there is posted once
  as `Authorization: Bearer` to `POST /session` (beside the page, not an API operation; a change, so the origin
  check applies), which answers 204 with the session cookie or 403; the page reloads and the server resumes the
  session: a page request with a valid cookie gets its token in the `<meta>` and no new cookie. The key is never
  kept in the browser (master kept it in local storage and sent it with every request).
- Not yet: a `Person` in the session (accounts), the hash state (`WindowKey`: no
  window exists yet: M10 builds it with the first window), offline states, budgets (no browser harness in the build
  yet: M10, with the browser tests at live density).
