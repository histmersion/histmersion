package com.histmersion
package domain.library.search
import com.histmersion.util.problem.Problem
import io.scalaland.chimney.dsl.*

import hearth.kindlings.optics.syntax.*

import com.histmersion.util.database.given
import com.histmersion.domain.catalogue.places.PlaceScope

import com.augustnagro.magnum.*
import com.histmersion.api.library.{Filter, Hit, SearchResult}
import com.histmersion.api.catalogue.Place
import com.histmersion.api.personal.UnreadPage
import com.histmersion.domain.library.Citekey
import com.histmersion.api.library.SearchHit
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Direction, "pending G12 (a domain names only lower places)")
@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
@tolerated(LintRule.G9PrefixRole, "pending G9 (namespaces, not prefixes)")
private[search] object SearchRepo:

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def count(filter: Filter, scope: PlaceScope = PlaceScope.empty)(using DbCon): RowCount =
    RowCount(FilterSql.countQuery(filter, scope).query[Int].run().headOption.getOrElse(0))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def unlocated(filter: Filter, scope: PlaceScope = PlaceScope.empty)(using DbCon): RowCount =
    val q =
      sql"SELECT count(*)::int FROM findings f JOIN sources s ON s.citekey = f.citekey WHERE ${FilterSql.sourceWhere(filter)} AND ${FilterSql.findingWhere(filter, scope = scope)} AND NOT EXISTS (SELECT 1 FROM finding_places fp WHERE fp.finding_id = f.id)"
    RowCount(q.query[Int].run().headOption.getOrElse(0))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def selectionCounts(filter: Filter, scope: PlaceScope = PlaceScope.empty)(using DbCon): Place.Counts =
    (FilterSql.selectionCountsQuery(filter, scope).query[(Int, Int, Int, Int)].run().head match
      case (s, f, a, e) =>
        Place.Counts(
          Place.Counts.Sources(s),
          Place.Counts.Findings(f),
          Place.Counts.Articles(a),
          Place.Counts.Events(e)
        )
    )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def sources(filter: Filter, snippetWords: Search.SnippetWords, scope: PlaceScope = PlaceScope.empty)(using
      DbCon
  ): SearchResult =
    val total = FilterSql.countQuery(filter, scope).query[Int].run().headOption.getOrElse(0)
    val rows = FilterSql.sourcesQuery(filter, snippetWords, scope).query[FilterSql.SourceRow].run()
    if rows.isEmpty then SearchResult.of(SearchResult.Total(total), Nil, UnreadPage.Offset(filter.offset.value.max(0)))
    else
      val citekeys = rows.map(_.citekey).toList
      val snippets: Map[Citekey, FilterSql.SnippetRow] =
        FilterSql.text(filter) match
          case Some(q) =>
            FilterSql
              .snippetsQuery(q, snippetWords, citekeys)
              .query[FilterSql.SnippetRow]
              .run()
              .map(s => s.citekey -> s)
              .toMap
          case None => Map.empty
      val byCk = FilterSql
        .findingsQuery(citekeys)
        .query[FindingHitRow]
        .run()
        .groupBy(_.citekey)
      val hits = rows.map { r =>
        val withSnippet = snippets.get(r.citekey) match
          case Some(sr) =>
            r.modify(_.snippet)
              .setTo(Some(SearchHit.Snippet(sr.snippet.value)))
              .modify(_.matchedHeading)
              .setTo(sr.heading.map(h => SearchHit.MatchedHeading(h.value)))
          case None => r
        val matched =
          if !filter.hasFindingCriteria then Nil
          else
            byCk.getOrElse(r.citekey, Vector.empty).toList.flatMap { fr =>
              val m = fr.toMatch
              val why = FilterSql.findingWhy(filter, m, fr.assignedPlaceIds, scope)
              if why.isEmpty then None else Some(m.modify(_.why).setTo(why))
            }
        Hit(withSnippet.toHit, matched, FilterSql.sourceWhy(filter, withSnippet))
      }
      SearchResult.of(SearchResult.Total(total), hits.toList, UnreadPage.Offset(filter.offset.value.max(0)))
