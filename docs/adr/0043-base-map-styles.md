# 0043. The base map styles: OSM Carto's readable map and a Patterson-style physical map

- Status: accepted
- Date: 2026-11-29

## Context

The base map styles (`web/styles/*.json`) were generated from the map-style spike (`spike/map-styles/styles.mjs`, with
its page `index.html`). A map of the past needs the land, the water and the names, not the modern clutter, and its
labels must stay readable over every tint. The values in the spike carry the reasons below.

## Decision

**Shared**
- Labels are Noto Sans: one design across Latin, Greek and Cyrillic (with Noto companions for Hebrew, Arabic,
  Armenian, Georgian, Syriac, Coptic…), the face OSM Carto, Protomaps and OpenFreeMap label with; sans, because at
  10–13 px on screen a sans reads better than a serif (OSM Carto's `fonts.mss`; Axis Maps' labelling guide). MapLibre
  loads the faces itself (`font-faces`, rasterised to SDF in the page): no glyph server, no other host.
- Every zoom is written on the 256-pixel raster grid (the zooms of OSM Carto's rules, Leaflet and the application) and
  moved once to MapLibre's 512-pixel grid (one less for the same scale).
- The satellite land cover exists only to zoom 7 in the build: it is its own source, cut to that one layer by the
  server (`?layers=`) and overzoomed beyond, since MapLibre would otherwise lose it at zoom 8.
- One elevation source reaches the deepest zoom kept anywhere (a focus region). A tile the server lacks is cut from its
  nearest ancestor and resampled bilinearly in metres (resampling terrarium's bytes would mix the high and low byte),
  then encoded back to terrarium PNG, so the relief is drawn once, never twice where a focus region overlaps.
- Contours (physical map, from zoom 11) are drawn only where a focus region holds them: outside one the coarse relief
  draws blobs, not contours.
- Names are placed in priority order; MapLibre places them across the whole view, never per tile.

**READABLE**: a general-purpose map in OSM Carto's tradition
- OSM Carto's land, water, forest, grass, scrub, sand, glacier and residential colours; rivers the water's colour, so
  they join the lakes and sea, with Carto's widths by zoom (0.7 px at 8 to 2.3 at 12); Natural Earth's major rivers
  before OSM's lines exist.
- Land cover pale: grass and scrub at small scales one pale tone, so the land does not mottle; satellite classes to
  zoom 8 at half strength (Positron and Voyager keep it ≤ 0.4), then OSM's wood and grass; no farmland (modern);
  built-up only as a pale grey. Deserts and farmland at small scales a shade deeper than Carto's, so cultivated plains
  read.
- Roads only the trunk network, faint and thin, from zoom 8, under the corpus's own lines; modern borders present but
  quiet (Carto's purple at half strength), since they are how a reader finds a place; a light relief, shadows only (no
  grey cast on flat land, after Patterson); no POIs, no buildings.
- Contrast on the land: country names 7.2:1, place names 13.9:1, minor places 6.5:1, physical names 6.2:1; water names
  4.7:1 on the water (darker than Carto's `#4d80b3`, which is 2.6:1).

**PHYSICAL**: the land's form first (Patterson, Esri Physical, Stamen Terrain)
- Restrained hypsometric tints, under 25 % saturation and lightness ≥ 78 %: a pale sage-khaki lowland (Patterson's
  arid/temperate cross-blend for the Mediterranean), warming to tan, then lighter grey-white above 2 500 m. Sea-level
  and lower pixels of the land relief are transparent, so the depth tints show through.
- The sea by depth (ETOPO1) at every zoom, under the land; the vector earth drawn over it is the coast, exact at any
  zoom, so the 1.8 km depth cells never spill onto land. The shelf is palest, with a visible step at its edge
  (~200 m), then darker to a mid-dark blue in the basins; close to the rejected "Natural" ramp the owner found right,
  a little less saturated.
- Soft multidirectional shading (Jenny, Imhof) with warm shadows and no highlight on flats; forest a faint veil
  (opacity ≤ 0.22); deserts against green cultivation so the Nile reads in Egypt; rivers darker than the sea so they
  read on tinted land, tapering by zoom.
- Physical names first; towns small and grey; no roads, no borders. Contrast: sea names 9.6:1 on the shelf, 5.2:1 at
  1 000 m, 4.2:1 at 2 000 m and on a halo of ≥ 8.5:1 deeper; place names 8.5:1 on the lowland tint; physical names
  6.9:1 on the 800 m tint.

## Consequences

- A style change is made in the spike and regenerated, so the reasons stay with the values here.
- A new label colour is checked against the tints it sits on, at the ratios above.

## Code

`spike/map-styles/styles.mjs` (`READABLE`, `PHYSICAL`, the fonts and zoom shift), `spike/map-styles/index.html` (the
`hmdem://` elevation protocol, contours), `modules/server/src/main/resources/web/styles/*.json`.
