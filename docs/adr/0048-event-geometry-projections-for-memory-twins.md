# 0048. Event geometry projections cross a format port

- Status: accepted
- Date: 2026-12-10

`EventService.InMemory` needs spatial envelopes and map anchors to agree with the Postgres
implementation. Its model part does not depend on a JSON library.

`Event.Geometry.Codec` is the format port. `GeometryCodec` decodes GeoJSON through
the already admitted Kindlings AST in catalogue-infra. It returns typed points, lines and
polygon rings. Empty collections are represented explicitly; malformed input is a problem.
The model computes envelopes and anchors from those typed parts. No JSON dependency or
database client enters the model.

Anchors follow the documented GEOS algorithms used by PostGIS: polygon scanlines choose
the widest interior interval, lines choose a vertex near the length-weighted centre, and
point collections choose a point near their mean. Mixed collections use their highest
dimension for an anchor and all their coordinates for an envelope. The original geometry
kind determines whether an outline can be rendered.

Regional outlines use the event's geometry, or the place's clipped geometry when available.
Their anchors continue to use the original geometry. `OutlineSimplification` computes surviving
ring indices with a Douglas-Peucker subdivision. It checks proposed segments against remaining
input segments and completed output segments, checks that a section does not jump another
component, and preserves each ring's minimum size. Closing endpoint simplification retains
the traversal order used by PostGIS.

The codec selects those indices from the original AST, retaining extra coordinate ordinates
such as altitude, and writes four decimal places without trailing zeros. No database or JSON
dependency enters the model. A shared service case checks clipped geometry, anchors, explicit
event geometry and tolerance. Six polygon examples across six tolerances compare exact
outline JSON with PostGIS, including holes, multiple polygons and altitude.

References: [PostGIS point on surface](https://postgis.net/docs/ST_PointOnSurface.html),
[GEOS polygon anchors](https://libgeos.org/doxygen/classgeos_1_1algorithm_1_1InteriorPointArea.html),
[line anchors](https://libgeos.org/doxygen/classgeos_1_1algorithm_1_1InteriorPointLine.html)
and [point anchors](https://libgeos.org/doxygen/classgeos_1_1algorithm_1_1InteriorPointPoint.html).
Outline references: [PostGIS topology-preserving simplification](https://postgis.net/docs/ST_SimplifyPreserveTopology.html)
and [GEOS simplification](https://libgeos.org/doxygen/classgeos_1_1simplify_1_1TopologyPreservingSimplifier.html).
