# Stream generated basemap archives from verified tile parts

Generated Natural Earth labels and downloaded ETOPO1 tiles use one archive planner. The planner
owns the padded prefix, content deduplication, consecutive tile runs, compressed metadata and
root/leaf directory layout. Natural Earth keeps bounded compressed tiles inline; bathymetry
keeps only tile descriptors in memory and streams staged files into the atomic output.

A staged descriptor records the tile's length and SHA-256. Publication checks both while
copying bounded blocks. A changed, truncated or extended input aborts the atomic write and
preserves the previous archive. Cancellation follows the same path. Successful publication
removes the work tree; failures retain completed tiles and empty missing-tile markers for resume.
Work trees identify the source URL so a changed provider cannot reuse another provider's parts.

ETOPO1 planning checks the zoom and tile budget before allocating coordinates, then orders
the inclusive geographic coverage by PMTiles tile identifier. A dry run performs no network or
storage writes. Applied downloads check usable disk space for staging and output plus the
configured reserve. In-memory storage has no disk-space measurement. Only newly requested tiles
enter the request-gap gate; cached parts and saved 404 results make no provider request.

The compact and full-world Natural Earth references remain byte-identical after sharing the
planner. ETOPO1 acquisition tests exercise real in-memory storage, scripted HTTP and delegated
failure injection around the atomic publication boundary.

Demanded ETOPO1 tiles use ordinary template GETs through the same checked HTTP client. The
existing demand state owns their request permits, pacing, duplicate-coordinate coalescing,
offline pause and bounded persistent sea cache. Empty 404 markers survive process restarts;
failed or oversized responses do not enter the cache.

The GEBCO format helpers keep grid-window and row-run arithmetic in the raster boundary.
Windows clamp in floating-point space before integer conversion, so a remote grid far from
the requested region cannot wrap an integer index. Row runs stop at physical discontinuities
and at the caller's byte limit; a window from a larger grid is refused. Signed elevations and
finite Terrarium rendering are bounded separately. Acquisition and sampling remain in basemap
infrastructure, which supplies the budgets and storage capability.

GEBCO acquisition pins each grid's size and ETag across metadata and row reads. Its work-tree
identity includes those versions, the source settings and the selected region. Matching staged
row runs survive retry; generated PNGs are recreated so a failed outside-region fallback does
not become a permanent zero tile. The row reader uses a byte-bounded LRU cache behind the
storage range port. Four quarter-pixel grid samples are averaged, ignoring no-data values;
edge tiles use one lazy ETOPO1 fallback and interior gaps remain zero, matching master.

Disk planning counts the grid runs, staged PNG estimate and output PNG estimate together.
Only a completed, verified archive replaces the current file. ETOPO1 and GEBCO settings choose
the acquisition path in the composition root; demanded tiles continue to use ETOPO1.

`SeaFloorPipelineSuite` runs both acquisitions with synthetic HTTP and checks the decoded archives:
ETOPO1 serves exactly the answered template tiles, GEBCO one rendered PNG for each tile its region
touches, both with their recorded source, region and fetch time. (Until 2026-12-23 the archives
were compared byte for byte with the pinned original service's output.)
