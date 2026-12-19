package com.histmersion
package domain.catalogue.places

import domain.catalogue.events.stored.AssetLinkTarget
import domain.catalogue.evidence.Attestation
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import kernel.boundary.db.UuidArrayDb.given
import util.data.exchange.{Bundle, Carried}
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator
import util.identity.{Origin, Record}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

final class PostgresPlaceExchange extends PlaceExchange.Repository:
  def removed(uid: Id[Record])(using WriteTx): Either[Problems, Unit] =
    val _ = sql"DELETE FROM places WHERE uid = $uid".update.written
    Right(())

  def imported(values: Vector[PlaceExchange.Recorded], at: Bundle.Time)(using WriteTx): Either[Problems, Unit] =
    values
      .foldLeft[Either[Problems, Unit]](Right(())) { (done, value) =>
        for
          _ <- done
          stored <- sql"SELECT id FROM places WHERE uid = ${value.mark.uid}".query[Place.Id].rows
          _ <- stored
            .filter(_ != value.place.id)
            .foldLeft[Either[Problems, Unit]](Right(()))((renamed, from) =>
              renamed.flatMap(_ => PlaceWriteQueries.rename(from = from, to = value.place.id)).map { _ =>
                val _ = sql"""UPDATE attestations SET target_id = ${value.place.id}
                      WHERE target_type = ${Attestation.TargetType.Place.wire} AND target_id = $from""".update.written
                val _ = sql"""UPDATE asset_links SET target_id = ${value.place.id}
                      WHERE target_type = ${AssetLinkTarget.Place.wire} AND target_id = $from""".update.written
              }
            )
        yield ()
      }
      .flatMap(_ =>
        values.foldLeft[Either[Problems, Unit]](Right(())) { (done, value) =>
          done.flatMap { _ =>
            val place = value.place
            val creator = StoredCreator.column(value.mark.creator)
            {
              val _ = sql"""INSERT INTO places (uid, origin, id, label, kind, geom, period, source, properties,
                    dataset, updated_at, creator, created_at)
              VALUES (${value.mark.uid}, ${value.mark.origin}, ${place.id}, ${place.label}, ${place.kind},
                ST_SetSRID(ST_GeomFromGeoJSON(${place.geometry}), 4326),
                int8range(${value.period.flatMap(_.start)}::bigint, ${value.period.flatMap(_.end)}::bigint, '[]'),
                ${place.source}, ${place.properties}::jsonb, 'local', ${value.mark.updated}, $creator, $at)
              ON CONFLICT (uid) DO UPDATE SET origin = EXCLUDED.origin, label = EXCLUDED.label,
                kind = EXCLUDED.kind, geom = EXCLUDED.geom, period = EXCLUDED.period,
                source = EXCLUDED.source, properties = EXCLUDED.properties, dataset = EXCLUDED.dataset,
                updated_at = EXCLUDED.updated_at""".update.written; Right(())
            }
          }
        }
      )
      .flatMap { _ =>
        values.foldLeft[Either[Problems, Unit]](Right(())) { (done, value) =>
          done.flatMap { _ =>
            val id = value.place.id
            for
              _ <- {
                val _ = sql"DELETE FROM place_names WHERE place_id = $id AND import_source = ''".update.written;
                Right(())
              }
              _ <- { val _ = sql"DELETE FROM place_relations WHERE child_id = $id".update.written; Right(()) }
              _ <- { val _ = sql"DELETE FROM place_links WHERE place_id = $id".update.written; Right(()) }
              _ <- { val _ = sql"DELETE FROM place_types WHERE place_id = $id".update.written; Right(()) }
              _ <- value.names.foldLeft[Either[Problems, Unit]](Right(())) { (done, name) =>
                done.flatMap { _ =>
                  val _ = sql"""INSERT INTO place_names (place_id, name, lang, period)
                      VALUES ($id, ${name.name}, coalesce(${name.lang}, ''),
                        int8range(${name.period.start}::bigint, ${name.period.end}::bigint, '[]'))
                      ON CONFLICT DO NOTHING""".update.written; Right(())
                }
              }
              _ <- value.relations.foldLeft[Either[Problems, Unit]](Right(())) { (done, relation) =>
                done.flatMap { _ =>
                  val _ = sql"""INSERT INTO place_relations (child_id, parent_id, kind, period)
                      SELECT $id, ${relation.parentId}, ${relation.kind},
                        int8range(${relation.period.start}::bigint, ${relation.period.end}::bigint, '[]')
                      WHERE EXISTS (SELECT 1 FROM places WHERE id = ${relation.parentId})
                      ON CONFLICT DO NOTHING""".update.written; Right(())
                }
              }
              _ <- value.links.foldLeft[Either[Problems, Unit]](Right(())) { (done, link) =>
                done.flatMap { _ =>
                  val _ = sql"""INSERT INTO place_links (place_id, scheme, external_id, relation)
                      VALUES ($id, ${link.scheme}, ${link.externalId}, ${link.relation})
                      ON CONFLICT DO NOTHING""".update.written; Right(())
                }
              }
              _ <- value.types.foldLeft[Either[Problems, Unit]](Right(())) { (done, kind) =>
                done.flatMap { _ =>
                  val _ = sql"""INSERT INTO place_types (place_id, type_label, period, citekey)
                      VALUES ($id, ${kind.typeLabel},
                        int8range(${kind.period.start}::bigint, ${kind.period.end}::bigint, '[]'), ${kind.citekey})
                      ON CONFLICT DO NOTHING""".update.written; Right(())
                }
              }
            yield ()
          }
        }
      }

  def labels(uids: Set[Id[Record]])(using ReadTx): Either[Problems, Map[Id[Record], Place.Id]] =
    val selected = uids.toVector.sortWith(_.precedes(_))
    sql"SELECT uid, id FROM places WHERE uid = ANY($selected::uuid[]) ORDER BY uid"
      .query[(Id[Record], Place.Id)]
      .rows
      .map(_.toMap)
  private type Candidate = (
      (Place.Id, Place.Label, Place.Kind, Option[Place.Geometry]),
      (Option[Year], Option[Year], Option[Place.Source], Option[Place.Properties]),
      Option[Place.Dataset]
  )

  def seed(using ReadTx): Either[Problems, PlaceExchange.Seed] =
    sql"""SELECT count(*)::int, md5(string_agg(id, ',' ORDER BY id COLLATE "C"))
          FROM places WHERE dataset = 'seed'"""
      .query[(Bundle.Reference.Count, Option[Bundle.Reference.Digest])]
      .rows
      .map(found =>
        found.headOption.fold(PlaceExchange.Seed.of(Vector.empty))(row => PlaceExchange.Seed(row._1, row._2))
      )

  def candidates(using ReadTx): Either[Problems, Vector[Place]] =
    sql"""SELECT id, label, kind, ST_AsGeoJSON(geom, 17), lower(period), upper(period) - 1,
                 source, properties::text, dataset FROM places ORDER BY id COLLATE "C"
       """
      .query[Candidate]
      .rows
      .map(_.map(place))

  def named(ids: Set[Place.Id], labels: Set[(Place.Kind, Place.Label)])(using ReadTx): Either[Problems, Vector[Place]] =
    val wanted = ids.toVector
    val kinds = labels.toVector.map(_._1)
    val keys = labels.toVector.map(pair => Place.Label.matchKey(pair._2))
    sql"""SELECT id, label, kind, ST_AsGeoJSON(geom, 17), lower(period), upper(period) - 1,
                 source, properties::text, dataset FROM places
          WHERE id = ANY($wanted::text[])
             OR (kind, regexp_replace(regexp_replace(lower(label), '[[:<:]](of|the|and)[[:>:]]', '', 'g'), '[^a-z0-9]+', '', 'g'))
                IN (SELECT * FROM unnest($kinds::text[], $keys::text[]))
          ORDER BY id COLLATE "C"
       """
      .query[Candidate]
      .rows
      .map(
        _.map(place).filter(found =>
          ids.contains(found.id) || labels
            .exists(pair => pair._1 == found.kind && Place.Label.matchKey(pair._2) == Place.Label.matchKey(found.label))
        )
      )

  private def place(value: Candidate): Place =
    Place(
      value._1._1,
      value._1._2,
      value._1._3,
      value._1._4,
      Place.Period(start = value._2._1, end = value._2._2),
      value._2._3,
      value._2._4,
      dataset = value._3
    )

  private type Head = (
      (Place.Id, Place.Label, Place.Kind, Option[Place.Geometry]),
      (Option[Year], Option[Year], Option[Place.Source], Option[Place.Properties]),
      (Id[Record], Id[Origin], Bundle.Time, String),
      Boolean
  )

  def records(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[PlaceExchange.Recorded]] =
    sql"""SELECT id, label, kind, ST_AsGeoJSON(geom, 17), lower(period), upper(period) - 1,
                 source, properties::text, uid, origin, updated_at, creator::text, period IS NULL
          FROM places WHERE dataset = 'local'
            AND (${scope.since}::timestamptz IS NULL OR updated_at > ${scope.since})
            AND ($after::uuid IS NULL OR uid > $after::uuid)
          ORDER BY uid LIMIT $size""".query[Head].rows.flatMap { heads =>
      heads.foldLeft[Either[Problems, Vector[PlaceExchange.Recorded]]](Right(Vector.empty)) { (done, head) =>
        val id = head._1._1
        for
          found <- done
          creator <- StoredCreator
            .read(head._3._4)
            .toRight(
              NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("places"), Schema.Column("creator")))
            )
          names <- sql"""SELECT name, lang, lower(period), upper(period) - 1 FROM place_names
                         WHERE place_id = $id AND import_source = ''
                         ORDER BY name COLLATE "C", lang COLLATE "C", import_ref COLLATE "C"
                      """
            .query[(Place.Name.Value, String, Option[Year], Option[Year])]
            .rows
          relations <- sql"""SELECT parent_id, kind, lower(period), upper(period) - 1 FROM place_relations
                             WHERE child_id = $id ORDER BY parent_id COLLATE "C", kind COLLATE "C"
                          """
            .query[(Place.Id, Place.Relation.Kind, Option[Year], Option[Year])]
            .rows
          links <-
            sql"""SELECT scheme, external_id, relation, import_source, import_ref, import_version FROM place_links
                         WHERE place_id = $id ORDER BY scheme COLLATE "C", external_id COLLATE "C",
                           relation COLLATE "C", import_source COLLATE "C", import_ref COLLATE "C"
                      """
              .query[
                (
                    (Place.Link.Scheme, Place.Link.ExternalId, Place.Link.Relation),
                    (Place.Link.ImportSource, Place.Link.ImportRef, Option[Place.Link.ImportVersion])
                )
              ]
              .rows
          types <- sql"""SELECT type_label, lower(period), upper(period) - 1, citekey FROM place_types
                         WHERE place_id = $id ORDER BY type_label COLLATE "C", lower(period) NULLS FIRST,
                           upper(period) NULLS LAST, citekey COLLATE "C" NULLS FIRST"""
            .query[(Place.Type.TypeLabel, Option[Year], Option[Year], Option[Place.Footprint.Citekey])]
            .rows
        yield found :+ PlaceExchange.Recorded(
          Place(
            id,
            head._1._2,
            head._1._3,
            head._1._4,
            Place.Period(start = head._2._1, end = head._2._2),
            head._2._3,
            head._2._4,
            dataset = Some(Place.Dataset("local"))
          ),
          Option.when(!head._4)(Place.Period(start = head._2._1, end = head._2._2)),
          names.map((name, lang, lo, hi) =>
            Place.Name(
              id,
              name,
              Place.Name.Lang.stored(lang),
              Place.Period(start = lo, end = hi),
              Place.Name.Manual(literal = false),
              Place.Name.ImportSource(""),
              Place.Name.ImportRef(""),
              None,
              None
            )
          ),
          relations.map((parent, kind, lo, hi) =>
            Place.Relation(childId = id, parentId = parent, kind, Place.Period(start = lo, end = hi))
          ),
          links.map((label, provenance) =>
            Place.Link(id, label._1, label._2, label._3, provenance._1, provenance._2, provenance._3)
          ),
          types.map((label, lo, hi, citekey) => Place.Type(id, label, Place.Period(start = lo, end = hi), citekey)),
          Carried.Mark(head._3._1, head._3._2, head._3._3, creator)
        )
      }
    }
