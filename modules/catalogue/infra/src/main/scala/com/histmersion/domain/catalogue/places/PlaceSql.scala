package com.histmersion
package domain.catalogue.places

import domain.kernel.time.Year
import kernel.boundary.db.NewtypeDb.given

import com.augustnagro.magnum.{sql, Frag}

private[catalogue] object PlaceSql:
  def site: Frag = sql"p.kind = 'site'"

  def inWindow(from: Option[Year], to: Option[Year], modernFrom: Year): Frag =
    inWindow(from = from, to = to, modernFrom = modernFrom, modern = PostgresPlaceRepository.modernSql(sql"p"))

  def inWindow(from: Option[Year], to: Option[Year], modernFrom: Year, modern: Frag): Frag =
    val window = sql"int8range($from::bigint, $to::bigint, '[]')"
    val undated = sql"lower_inf(p.period) AND upper_inf(p.period)"
    val shownModern = to.forall(y => !modernFrom.follows(y))
    val byFindings =
      sql"EXISTS (SELECT 1 FROM finding_places fp JOIN findings f ON f.id = fp.finding_id WHERE fp.place_id = p.id AND f.period && $window AND NOT (lower_inf(f.period) AND upper_inf(f.period)))"
    val byEvents =
      sql"EXISTS (SELECT 1 FROM events e WHERE e.place_id = p.id AND e.outer_span && $window AND NOT (lower_inf(e.outer_span) AND upper_inf(e.outer_span)))"
    if shownModern then sql"p.period && $window AND (NOT ($undated) OR $modern OR $byFindings OR $byEvents)"
    else sql"p.period && $window AND NOT $modern AND (NOT ($undated) OR $byFindings OR $byEvents)"

  def dated: Frag = sql"NOT ${PostgresPlaceRepository.undatedImportSql}"
  def informative: Frag = sql"p.label !~* ${PostgresPlaceRepository.uninformativeLabel}"
  def basis: Frag = PostgresPlaceRepository.timeBasisSql(sql"p")
