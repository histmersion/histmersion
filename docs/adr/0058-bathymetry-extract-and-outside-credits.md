# Bathymetry extract and outside credits

Date: 2026-12-11

## Decision

Bathymetry status credits the source recorded in the existing archive, independently of the
source selected for the next acquisition. When on-demand fetching is enabled and the credits
differ, it appends `; outside it, ` followed by the configured ETOPO1 credit. Empty or absent
recorded credit falls back to ETOPO1. Equal credits appear once. Absent and unreadable archives
use the configured ETOPO1 credit. Other layers retain their configured credit.

`StorageBasemapStore` reads the metadata JSON once per indexed archive version and retains its
top-level attribution separately from the optional Histmersion provenance. External archives
can have attribution without that provenance block. `LayerSource.outsideAttribution` carries
the ETOPO1 credit when the selected acquisition source is GEBCO; its existing attribution still
belongs to generation. Server wiring supplies both from the existing configuration keys.

## Evidence

The behavior follows `BasemapService.info` and `seaCredit` at pinned master
`097d9e7d49180b4add395f3e21a9276f6ea7ffd6`. Two integration regressions reproduced the missing
GEBCO credit before this change. Pure and storage-backed cases cover enabled and disabled
on-demand policies, unchanged whitespace, equal credits, blank and malformed fields, archive
replacement, absent and corrupt archives, and coexistence with source/date provenance.
Both recorded sea-floor archives also retain their credits after the configured source changes.
