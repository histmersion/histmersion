# Map tile predicates and layer inputs

Date: 2026-12-12

## Decision

The sites layer resolves its time window and site classification. Place-name and
place-scope resolution belong to event selection; ignored filters must not add
gazetteer reads before a sites cache lookup. The original request values remain
available for the layer's captured request/version ETag.

The closed site-kind predicate is a SQL constant owned by `PlaceSql`. It matches
the adopted `places_site_map` and `places_site_undated` partial-index predicates.
A generic prepared plan cannot prove those predicates from a kind parameter.
The known modern-year branch is likewise selected as a fixed true/false SQL
fragment. Coordinates, years, identifiers and classification inputs are bound
parameters.

## Evidence

The first restored-volume run measured next's sites first-read p95 at 483.5 ms,
against master's 68.4 ms, while warm sites p95 was 13.7 ms. The shared tile
contract checks selection, counted cells, request/version tags and invalidation
on both stores. The repeated volume measurements and their budget result are
recorded in `rewrite/m6/acceptance.md`.
