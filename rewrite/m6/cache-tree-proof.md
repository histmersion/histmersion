# Combined basemap cache tree against the original service

`tools/refactor/MakeBasemapTreeFixtures.py` replays the basemap workload from
`DataTreeOracleSuite.basemapRun` through the unmodified service at master
`097d9e7d49180b4add395f3e21a9276f6ea7ffd6`. Jobs execute inline, HTTP returns fixture
bytes, and archive timestamps use the Unix epoch. No database or live upstream is used.

The original fake-URL replay must match every basemap line in the original committed
`data-tree.txt` before the recorder exports anything. A second original replay uses HTTPS
source URLs accepted by the new outbound policy. These URLs are actual inputs to that
service; their metadata and every output file are retained without normalization. Both
trees, all file sizes and SHA-256 values, and the complete binary files are committed.

`BasemapTreeOracleSuite` performs the same sequence against both the in-memory store and
a mounted directory:

1. Fetch vector, terrain, physical names and bathymetry for `22,35,29,41`.
2. Fetch the named Crete focus and a deeper terrain extract for `22.5,37.4,23.2,37.9`.
3. Demand two vector coordinates, two terrain coordinates and one bathymetry coordinate.
4. Remove only the named Crete focus.
5. Compare every surviving directory and every file's size, SHA-256 and complete bytes.

The replay fixes time during archive acquisition and advances it during demand reads so
the rate limiter can make progress. Demand timing does not rewrite archive timestamps.
The expected tree includes all four base archives, the remaining bbox focus, remote heads
and source metadata, and the surviving demanded vector and terrain tiles. Comparing the
complete path manifest also detects extra work directories and missing empty directories.

The first comparison failed on the base terrain archive: its upstream metadata retained
`roads` and `places`, whereas the original applied the configured whole-layer omissions.
The base terrain plan now carries that metadata policy from the vector settings. Focus
plans clear it, matching the original focus acquisition; terrain tile bytes are never
vector-filtered. The recorded expected files are unchanged.

The recorder also retains each real queued job description before running its body. Both
store replays compare all three HTTPS descriptions unchanged: all four base layers, named
Crete and the automatic bbox focus. The controller stores the same pure description in the
job's purpose. Focus downloads take their default zoom from the existing terrain on-demand
setting, as the original does.

This establishes the combined cache-tree and queued-description comparisons. Dataset credits
are checked separately against all seventeen original records through the shared handler,
REST, MCP and the generated CLI catalogue (ADR 0064). The actual catalogue contribution and
basemap storage entry now have separate original-record comparisons, including populated
archive, unfinished-download and cache details, all three demanded-cache labels and the
shared settings-read operation (ADR 0065). The broader About storage report remains
incomplete. Download controls and the separate job-kind subject comparison are recorded in
[ADR 0063](../../docs/adr/0063-cooperative-basemap-job-controls.md).
The [acceptance record](acceptance.md#4-s5b-implementation-evidence-and-review) covers the
completed local verification and the required checks and review before #461 lands.
