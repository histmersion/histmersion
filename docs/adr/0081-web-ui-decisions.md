# 0081. The web UI: styling in CSS, MapLibre behind the app's own map interface, settings in the file, Wikipedia last

- Status: accepted (decided 2026-09-29, 2026-10-20 and 2026-10-28; recorded from the retired
  `docs/research-web-ui-mobile-sources-upload.md`, `docs/research-map-styles.md` and `docs/research-web-ui.md`)
- Date: 2026-12-23

## Context

The page was redesigned in three steps in autumn 2026: a mobile layout, a new map engine, and a visual redesign of
every screen. The owner decided each step's open questions. Next's web page is rebuilt for parity (milestone M10), and
these decisions bind it as they bound master's.

## Decision

- **Styling lives in CSS (2026-09-29).** Every style that was inlined in Scala moved into the stylesheet, behind
  classes, so the layout can change with media queries and the theme can be swapped with CSS alone. The mobile layout
  is built on top of that, not beside it.
- **MapLibre GL JS is the map (option C, 2026-10-20).** The overlays moved into it and Leaflet was removed. The base
  maps are exactly *Readable* and *Physical* (vector, local data; ADR 0043) plus the online rasters (OSM Standard,
  Muted/HOT, Dark) as raster sources; the nine earlier presets and their tooling were deleted. The page reaches the map
  only through an interface of its own (surface, engine, base map spec, shape sets, markers), and one adapter is the
  only code that names MapLibre, so a later change of map library rewrites only the adapter.
- **The redesign's screens were accepted (2026-10-28)**, with these decisions:
  - **Theme:** one button cycling *system → light → dark*, as in the documentation site; system by default.
  - **Fonts:** shipped with the app (Source Sans 3, Source Serif 4).
  - **Opening the filters or resizing the right sidebar must not reload or visibly redraw the map**, and a regression
    test keeps it that way.
  - **Settings live in the `.conf` file, never in the database:** a person must be able to repair a broken
    configuration without the web UI, the database or the server running. The settings screen and setup write the
    file, keeping its comments and unknown keys, and trigger a reload.
  - **Wikipedia is supplementary**, never ranked above querying the research databases. Finding literature starts from
    recent reviews and the most-cited work, then the citation graph; Wikipedia's references come last, to catch gaps.
    The `discover` tool's description and the user guide say the same.
  - **Event icons:** burial is a gravestone, palace a crown on a colonnade, shipwreck the period galley sinking,
    eruption a cone with an ash cloud, earthquake a house with shake lines, tsunami one big breaker that reads at
    15 px, siege three swords closing on a house, collapse the state-formation crown cracked and toppling, invasion a
    sword driven into a house.

## Consequences

- A theme is a block of CSS tokens; no colour or layout state is set from Scala.
- A broken settings file is fixed with a text editor, never through a running server.

## Code

- `modules/web-kernel/src/main/css/style.css` and the vendored fonts under
  `modules/server/src/main/resources/web/vendor/source-fonts/`
- `modules/web-kernel/src/main/scala/com/histmersion/web/kernel/map/MapSurface.scala` (the map interface)
- `modules/util/settings/model/src/main/scala/com/histmersion/util/settings/SettingsFile.scala` and
  `modules/server/src/main/scala/com/histmersion/server/StoredSettingsFile.scala` (settings written to the file)
- `skills/trailhead/SKILL.md` (Wikipedia last)
- `rewrite/design/web.md`
