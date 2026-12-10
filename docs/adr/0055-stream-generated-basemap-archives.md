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
