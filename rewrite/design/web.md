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
