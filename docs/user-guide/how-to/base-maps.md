# Base maps

The map under your sources and events is one of five **base maps**, chosen in the menu at the end of
the layer buttons ([The base map](../exploring/web-ui.md#the-base-map)). Two are drawn in your browser
from files your own server keeps, so they work without the internet; three are OpenStreetMap's tiles
from the internet.

| base map | drawn from | what it shows |
|---|---|---|
| **Readable** (the default) | this server's download | a general-purpose map in the colours of OpenStreetMap's standard map: land and water, pale land cover, a light relief, rivers, faint main roads and dashed country borders, towns and villages by size, and the names of countries, seas, gulfs, islands, mountain ranges, rivers and peaks; the sea flat, or lightly shaded by its depth when you turn on *Sea depth* |
| **Physical** | this server's download | the land's form first: the relief shaded from several directions, the ground coloured lightly by its height, the sea coloured by its depth (pale over the shallow shelves, darker blues over the deep basins), forest, fields, scrub, rock, sand and ice as faint veils at every zoom, rivers darker than the sea; physical names (seas, ranges, lakes, rivers, islands, peaks) and small town names; no roads or borders. Close in, contour lines where the relief is detailed enough (a focus region, or the on-demand relief) |
| **Standard (online)** | OpenStreetMap's tile servers (or `ui.tiles`) | today's standard OpenStreetMap |
| **Muted (online)** | OpenStreetMap France's Humanitarian style | the same in quieter colours |
| **Dark (online)** | the Standard tiles, inverted | a dark map |

Readable and Physical show **today's landscape**, and a notice in their corner says so: coastlines,
rivers, lakes and vegetation were different in the past. Read a site's setting from your sources, not
from the background.

<figure markdown>
  ![The Aegean on the Readable map with the corpus's events: land and sea in OpenStreetMap's colours, the names of seas, islands and towns, the notice in the corner](../assets/screenshots/basemap-readable.png){ loading=lazy }
</figure>

<figure markdown>
  ![The Aegean on the Physical map: shaded mountains, the land coloured by height, the sea darker over its deep basins, the names of seas and ranges](../assets/screenshots/basemap-physical.png){ loading=lazy }
</figure>

<figure markdown>
  ![The Argolid around Mycenae at zoom 12 on the Readable map: woods, scrub and fields in pale colours over a light relief, a main road](../assets/screenshots/readable-mycenae.png){ loading=lazy }
</figure>

<figure markdown>
  ![The Argolid around Mycenae at zoom 12 on the Physical map: the plain and the hills shaded, a river, contour lines every 20 m](../assets/screenshots/physical-mycenae.png){ loading=lazy }
</figure>

## What each needs downloaded

Both are drawn from the download described in [Open data → The base map's data](open-data.md#the-base-maps-data):

| base map | needs | and draws, when downloaded |
|---|---|---|
| Readable | the vector layer **with** roads, places and borders (`histmersion basemap fetch --keep-all`) | the relief, the physical names |
| Physical | the vector layer (the default download is enough) | the relief, the sea floor, the physical names |
| Physical's contours | relief deeper than the extract: the **on-demand relief** (`basemap.terrain.on-demand.enabled`, on by default), or a **focus region** (`histmersion basemap fetch --layer terrain --focus aegean`) | — |
| the sea's depth | the sea floor (`histmersion basemap fetch --layer bathymetry`, part of the default download) | — |

A base map whose vector layer lacks something is marked "needs the full download" in the menu and drawn
with what is there. With neither a focus region nor the on-demand relief the contour option is disabled,
its line saying what to run; without the sea floor the *Sea depth* option is.

`histmersion basemap status` says what the download holds, which base map lacks something in it, and
the command that adds it. With `ui.base-map-source = "auto"` (the default) the page offers only the
local maps — and asks no other computer for anything — as soon as one of the two can be drawn whole;
`local` and `online` fix the choice ([Working offline](offline.md#choosing-the-maps-the-page-offers)).

The JSON status from `GET /api/basemap` includes `onDemand` for each available layer that has
on-demand settings. It reports whether fetching is enabled, its maximum zoom, the cache's
relative location, stored tile count, bytes used and byte ceiling. A saved missing-tile answer
counts as one tile and zero bytes; saved archive directories are separate from that usage.
After a provider failure, `offlineUntil` gives the end of the retry pause. It disappears when
the pause expires; the next map request can then try the provider again. Reading status
does not contact the provider.

Status also reports free bytes on the cache volume, configured focus regions and the layers
each style needs from the current download. Its hints distinguish an older narrow download,
missing physical names and omitted vector layers. `world` uses latitude limits ±85.05°, as in
the original application; explicit numeric bounds can include the poles.

When a detailed relief tile is unavailable, the server can enlarge the nearest stored parent tile,
up to `basemap.sampling.ancestor-levels` levels away (six by default). It tries detailed tiles from
focus regions and the on-demand source first. The fallback stays within the deepest level offered
by those sources; it does not extend the map's configured detail indefinitely. An offline request
can therefore still show coarser relief.

`basemap.sampling.max-pixels` limits the size of a decoded parent. The decoded and rendered caches
retain at most `basemap.sampling.decoded-cache-entries` and `basemap.sampling.rendered-cache-entries`
tiles respectively; setting either cache limit to zero disables that cache. Replacing a downloaded
parent changes the relief on the next request.

## Pause or cancel a download

A base-map fetch returns a job id. Use `histmersion jobs pause <id>` to request a pause,
then `histmersion jobs show <id>` to check when its status becomes `paused`. The current
request must finish or stop before the worker acknowledges the pause. The previous map
remains available while the replacement is incomplete.

`histmersion jobs resume <id>` repeats the requested fetch and reuses completed download
parts; layers that finished before the pause may be fetched again. Resume is refused while
the old worker is still running, after the server has restarted, or while another download
is queued or running. `histmersion jobs cancel <id>` cancels a queued or paused download immediately,
or requests a cooperative stop of a running one. An ended job cannot be resumed or cancelled.

When the server starts, queued or running downloads from the previous process are marked
failed with an interrupted reason. Paused and ended jobs keep their status.

The same actions are `POST /api/jobs/{id}/pause`, `/resume` and `/cancel`, and MCP tools
`job_pause`, `job_resume` and `job_cancel`. They require permission to change settings,
as fetching a base map does. The job response can still say `running` while a requested
stop is being acknowledged; read the job again to see its final stopped state.

## Downloading regions from the page

**About › Map regions** does what `histmersion basemap fetch` does, without the command line:

1. Pick a **region** — the configured one, a named one (the focus regions: `aegean`, `argolid`, …), the
   whole world — or type a box of your own (west, south, east, north, in degrees).
2. Choose what to **download**: *the map, every layer* (it takes the place of the region downloaded now)
   or *the detailed relief* (zooms 9–12, kept beside the map until you remove it). The *deepest zoom* is
   optional; blank keeps the configured one.
3. **Check the size.** The server works out what the download would hold, without downloading it, and
   the window lists it layer by layer and zoom by zoom, so you can choose a shallower zoom first.
4. **Download.** The button works only for what was just checked; the window follows the job until it
   ends (the Jobs window shows it too).

Above the form, the window lists what is downloaded — the map's region and each detailed-relief region,
with their sizes — and removes a region with its **remove** button (*remove everything* asks once more
before it deletes the whole download). Downloading and removing need the API key when the server asks
for one.

## Map options

The button beside the menu opens the options for Readable and Physical. They are your own, remembered
by this browser, and apply at once:

| option | what it does |
|---|---|
| **Names** | the base map's names on or off (your corpus's names stay) |
| **Language** | *English*, *Local* (each name in its own language and script) or another language; a name missing in it falls back to English, then to the local name. The default for everyone is `basemap.labels.language` |
| **Contour lines** | Physical only: lines of equal height from zoom 11, every 100 m, then 50, 20 and 10 m as you zoom in, traced from the focus regions' relief and, elsewhere, from the on-demand relief. When none are drawn in the view, a line under the option says why: zoomed out too far ("zoom in to see contours"), or outside every focus region with the on-demand relief off (the lines there follow the coarse relief) |
| **Sea depth** | the sea coloured by its depth, from NOAA's ETOPO1 sea floor: on by default in Physical (graded blues, the shelves palest), off in Readable, where turning it on adds a light shading to its flat water. Remembered for each of the two maps |

**Reset** returns to the defaults. The online maps have no options.

<figure markdown>
  ![The map options over the Physical map: names, their language, contour lines](../assets/screenshots/map-options.png){ loading=lazy }
</figure>

## Fonts, credits and computers without a graphics card

- **The names** are drawn in Noto Sans — Latin, Greek and Cyrillic, with its Arabic, Armenian,
  Georgian and Hebrew companions (SIL Open Font License 1.1) — served by Histmersion itself from
  `web/vendor/noto-sans/`, only the parts a name needs; no font service is asked.
- **The credits** of each base map are in the box at the map's lower left corner, under the note on today's terrain (the only thing in it on an online map): © OpenStreetMap contributors (ODbL) and Protomaps for the vector layer, Natural
  Earth for the physical names, © Mapterhorn with the Copernicus elevation model for the relief, and
  ETOPO1 (NOAA) via Mapzen's terrain tiles for the sea floor — or the GEBCO_2026 Grid, when the sea floor
  was fetched from GEBCO (`basemap.bathymetry.source = gebco`); for the online maps, OpenStreetMap and
  the tile server.
- **The map is drawn with WebGL.** On a computer whose browser has no graphics card to draw with (a
  virtual machine, a remote desktop, a browser with hardware acceleration switched off), the page
  draws Readable and Physical without their relief and contours, which keeps them quick, and a line of
  the notice says so. Switching hardware acceleration on in the browser's settings brings them back.
  Every base map, the online raster ones included, needs WebGL 2: a browser without it (WebGL off,
  or WebGL 1 only) shows a message in the map's place instead of a map, and the rest of the page works.
