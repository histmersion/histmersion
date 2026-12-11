# Pinned combined basemap workload

The unmodified service at master `097d9e7d49180b4add395f3e21a9276f6ea7ffd6` produced both trees.
The workload is DataTreeOracleSuite.basemapRun: fetch four layers, create named Crete and
bbox focus archives, demand five coordinates, and remove only Crete. Original test helpers
produce the vector/terrain archives and two GeoJSON inputs. Jobs execute inline and the clock
is the Unix epoch; neither a network service nor a database is used.

The fake-URL replay first has to match every basemap line from the committed original
data-tree.txt. The second replay uses granted HTTPS URLs because the new outbound policy
requires HTTPS. Its different source strings are actual inputs to the original service;
no archive, metadata, tile or recorded answer is normalized. Both complete trees and every
file's size and SHA-256 are retained. The tree text follows the original snapshot format,
which omits PMTiles lengths; manifests and binary files preserve those too.

The inputs also retain the original queued job descriptions for both URL replays.

Regenerate with `python3 tools/refactor/MakeBasemapTreeFixtures.py --reference-checkout <pinned-checkout>`
under the repository's pinned JDK.
