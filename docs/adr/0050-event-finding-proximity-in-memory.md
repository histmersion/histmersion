# 0050. Event finding proximity uses a typed local projection

- Status: accepted
- Date: 2026-12-10

The event entry and lead reads inspect findings without owning the library's finding model.
`Event.FindingRef.Located` is the catalogue's projection: identity, citation, claim, optional
point and period. The memory twin stores these projections in `CatalogueState.eventFindings`.
The Postgres implementation continues to read the adopted findings table.

The memory twin applies the same bounded-period and expanded-envelope predicates as the
repository before measuring distance. An entry uses the link radius, year margin and result
limit; lead counts use their own defaults or the caller's requested radius and margin.
Results sort by year gap, distance and finding identity before applying the entry limit.
An event without geometry inherits its place's geometry for this calculation.

Geography distances use the WGS84 ellipsoid, in kilometres. `Geodesy` evaluates Vincenty's
inverse equations for ordinary pairs. Near antipodes, where the inverse iteration may not
converge, it solves the direct equations for the endpoint using damped Newton steps from
multiple initial bearings, then selects the shortest converged path. Failure to converge is
an arithmetic fault, never a spherical approximation or an omitted finding.

The direct PostGIS comparison includes coincident points, poles, a dateline crossing, exact
antipodes, forty nearby antipodal pairs and two hundred other deterministic pairs. It checks
distance to one millimetre. The shared service contract checks temporal boundaries, missing
coordinates, unbounded periods, inherited geometry, ordering, nonzero distances and limits.

References: [PostGIS geography distance](https://postgis.net/docs/ST_Distance.html),
[Vincenty's equations](https://www.movable-type.co.uk/scripts/latlong-vincenty.html).
