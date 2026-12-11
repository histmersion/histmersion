---
name: web-page
description: Use when changing the Histmersion web page's behaviour — requests, state, markup, the map, performance.
---

# The web page (G96, G104–G110)

- **Markup:** one markup type, reaching the DOM only through the sink. HTML is sanitised, and every page has a CSP.
- **Requests:**
  - Every request goes through one type, authorised the same way.
  - Script can't read the key.
- **State:**
  - Typed state keys and one path function.
  - The page reads `/api/config`, and embeds no literals.
- **The page and the server agree on a build version.**
- **Real time:** whatever a hover, keystroke or drag changes updates in ≤ 100 ms perceived (≤ 50 ms server).
  Performance is measured at real data volumes with all layers on, never on a small fixture.
