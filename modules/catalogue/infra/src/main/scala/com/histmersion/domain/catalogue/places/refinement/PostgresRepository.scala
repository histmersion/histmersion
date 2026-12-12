package com.histmersion
package domain.catalogue.places.refinement

import domain.catalogue.places.Place
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.{rows, written}
import util.identity.Reference

import com.augustnagro.magnum.sql

final class PostgresRepository extends Service.Repository:
  def pending(refresh: SiteType.Refresh)(using ReadTx): Either[Problems, Vector[SiteType.Pending]] =
    val target = Reference.Kind.Place.wire
    val asked = refresh match
      case SiteType.Refresh.Reuse   => sql"p.site_type_checked_at IS NULL"
      case SiteType.Refresh.Refresh => sql"TRUE"
    sql"""SELECT p.id, upper(substr(p.id, 10)), p.properties->>'class' FROM places p
          WHERE p.import_source = 'wikidata' AND p.id ~ '^wikidata_q[1-9][0-9]*$$' AND $asked
            AND (EXISTS (SELECT 1 FROM finding_places fp WHERE fp.place_id = p.id)
                 OR EXISTS (SELECT 1 FROM media_links m WHERE m.target_type = $target AND m.target_id = p.id))
          ORDER BY p.id"""
      .query[(Place.Id, SiteType.Item, Option[SiteType.Item])]
      .rows
      .map(_.map((id, item, imported) => SiteType.Pending(id, item, imported)))

  def setTypes(results: Vector[SiteType.Result])(using WriteTx): Either[Problems, Unit] =
    results.foreach { result =>
      val kind = result.kind.map(_.wire)
      val _ = sql"""UPDATE places SET site_type = $kind, site_type_checked_at = now()
                    WHERE id = ${result.id} AND import_source = 'wikidata'""".update.written
    }
    Right(())
