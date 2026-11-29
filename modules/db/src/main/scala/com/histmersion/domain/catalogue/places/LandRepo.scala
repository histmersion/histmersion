package com.histmersion
package domain.catalogue.places

import com.histmersion.util.database.given
import com.histmersion.util.database.NewtypeColumns.given

import com.augustnagro.magnum.*
import com.histmersion.domain.catalogue.Place
import com.histmersion.util.database.Unused
import com.histmersion.lint.{atBoundary, BoundaryKind}

@atBoundary(BoundaryKind.Sql, "reads and writes the land tables and their row codecs")
private[places] object LandRepo:

  private val PieceVertices = 256

  private val Sep = "\u001f"

  def replace(geometries: List[BPlaceRow.Geom])(using DbCon): RowCount =
    val _ = sql"TRUNCATE land".update.run()
    Unused(
      batchUpdate(geometries) { g =>
        sql"""INSERT INTO land (geom)
            SELECT ST_Subdivide(ST_CollectionExtract(ST_MakeValid(ST_SetSRID(ST_GeomFromGeoJSON($g), 4326)), 3),
                                $PieceVertices)""".update
      },
      Unused.Why.Idempotent
    )
    RowCount(sql"SELECT count(*)::int FROM land".query[Int].run().head)

  /** Statistics for a freshly loaded `land`: clipping runs right after, so the planner uses the index rather than
    * guess.
    */
  def analyze()(using DbCon): Unit =
    val _ = sql"ANALYZE land".update.run()

  val ReclipBatch = 100

  def polities()(using DbCon): List[Place.Id] =
    sql"SELECT id FROM places WHERE kind = 'polity' AND geom IS NOT NULL ORDER BY id"
      .query[String]
      .run()
      .toList
      .map(id => Place.Id.assume(id))

  def reclip(batch: List[Place.Id])(using DbCon): Unit =
    val list = batch.mkString(Sep)
    Unused(
      sql"""UPDATE places SET geom_clipped = clip_to_land(geom)
            WHERE id = ANY(string_to_array($list, $Sep))""".update.run(),
      Unused.Why.Idempotent
    )

  def clipped()(using DbCon): RowCount =
    RowCount(sql"SELECT count(*)::int FROM places WHERE geom_clipped IS NOT NULL".query[Int].run().head)

  def pieces()(using DbCon): RowCount =
    RowCount(sql"SELECT count(*)::int FROM land".query[Int].run().head)
