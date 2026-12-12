package com.histmersion
package domain.catalogue.places

import domain.kernel.time.Year
import kernel.boundary.db.NewtypeDb.given

import com.augustnagro.magnum.{sql, Frag}

private[catalogue] object PlaceSql:
  def site: Frag = sql"p.kind = 'site'"

  def inWindow(from: Option[Year], to: Option[Year], modernFrom: Year): Frag =
    val window = sql"int8range($from::bigint, $to::bigint, '[]')"
    val undated = sql"lower_inf(p.period) AND upper_inf(p.period)"
    val modern = PostgresPlaceRepository.modernSql(sql"p")
    val shownModern = to.forall(y => !modernFrom.follows(y))
    val modernOn = if shownModern then sql"true" else sql"false"
    val byFindings =
      sql"EXISTS (SELECT 1 FROM finding_places fp JOIN findings f ON f.id = fp.finding_id WHERE fp.place_id = p.id AND f.period && $window AND NOT (lower_inf(f.period) AND upper_inf(f.period)))"
    val byEvents =
      sql"EXISTS (SELECT 1 FROM events e WHERE e.place_id = p.id AND e.outer_span && $window AND NOT (lower_inf(e.outer_span) AND upper_inf(e.outer_span)))"
    sql"p.period && $window AND (($modern AND $modernOn) OR (NOT ($undated) AND NOT $modern) OR (NOT $modern AND ($undated) AND ($byFindings OR $byEvents)))"

  def dated: Frag = sql"NOT ${PostgresPlaceRepository.undatedImportSql}"
  def informative: Frag = sql"p.label !~* ${PostgresPlaceRepository.uninformativeLabel}"
  def basis: Frag = PostgresPlaceRepository.timeBasisSql(sql"p")
