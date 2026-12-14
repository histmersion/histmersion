package com.histmersion
package domain.catalogue.places

import domain.catalogue.events.Event
import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.rows

import com.augustnagro.magnum.sql
import io.scalaland.chimney.dsl.*

final class PostgresPictureCatalogue extends PictureCatalogue.Repository:
  def snapshot(using ReadTx): Either[Problems, PictureCatalogue] =
    for
      places <-
        sql"""SELECT id, label, kind, CASE WHEN start_unknown THEN NULL ELSE lower(period) END, upper(period) - 1,
                        ST_Y(ST_PointOnSurface(coalesce(geom_clipped, geom))),
                        ST_X(ST_PointOnSurface(coalesce(geom_clipped, geom)))
                      FROM places ORDER BY id COLLATE "C""""
          .query[
            ((Place.Id, Place.Label, Place.Kind), (Option[Year], Option[Year]), (Option[Place.Lat], Option[Place.Lon]))
          ]
          .rows
      events <- sql"""SELECT id, label, wikidata, lower(outer_span), upper(outer_span) - 1
                      FROM events ORDER BY id COLLATE "C""""
        .query[((Event.Id, Event.Label, Option[Event.Wikidata]), (Option[Year], Option[Year]))]
        .rows
      names <- sql"""SELECT place_id, name FROM (SELECT DISTINCT place_id, name FROM place_names) AS names
                      ORDER BY place_id COLLATE "C", name COLLATE "C""""
        .query[(Place.Id, Place.Name.Value)]
        .rows
      links <- sql"""SELECT place_id, scheme, external_id, relation FROM place_links
                      ORDER BY place_id COLLATE "C", scheme COLLATE "C", external_id COLLATE "C""""
        .query[(Place.Id, Place.Link.Scheme, Place.Link.ExternalId, Place.Link.Relation)]
        .rows
      placements <- sql"""SELECT place_id, finding_id FROM finding_places
                           ORDER BY place_id COLLATE "C", finding_id COLLATE "C""""
        .query[(Place.Id, FindingPlaces.Finding.Id)]
        .rows
    yield PictureCatalogue(
      places.map { case ((id, label, kind), (start, end), (lat, lon)) =>
        PictureCatalogue
          .Site(id, label, kind, Place.Period(start = start, end = end), lat.zip(lon).map(Place.Point.apply))
      },
      events.map { case ((id, label, wikidata), (start, end)) =>
        PictureCatalogue.Occurrence(id, label, wikidata, Place.Period(start = start, end = end))
      },
      names.map(_.transformInto[PictureCatalogue.Name]),
      links.map(_.transformInto[PictureCatalogue.Link]),
      placements.map(_.transformInto[PictureCatalogue.Placement])
    )
