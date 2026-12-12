package com.histmersion
package domain.library.sources

import domain.catalogue.evidence.passages.Passage
import domain.catalogue.events.Event
import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import domain.library.Citekey
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.rows

import com.augustnagro.magnum.sql

import java.time.Clock

final class PostgresPassageSource(
    sources: PostgresSourceRepository,
    clock: Clock
) extends Passage.Source:
  def canonical(citekey: Event.Citekey)(using ReadTx): Either[Problems, Option[Event.Citekey]] =
    sql"""SELECT s.citekey, s.citekey, 0 FROM sources s WHERE s.citekey = $citekey
          UNION ALL
          SELECT a.alias, a.citekey, 1 FROM source_aliases a WHERE a.alias = $citekey"""
      .query[(Event.Citekey, Event.Citekey, Int)]
      .rows
      .map(_.minByOption(_._3).map(_._2))

  def naming(name: Passage.Source.Name, limit: Passage.Source.Limit)(using
      ReadTx
  ): Either[Problems, Vector[Event.Citekey]] =
    sql"""SELECT citekey FROM source_chunks WHERE tsv @@ phraseto_tsquery('english', $name)
          GROUP BY citekey ORDER BY count(*) DESC, citekey COLLATE "C" LIMIT $limit"""
      .query[Event.Citekey]
      .rows

  def find(citekey: Event.Citekey, search: Passage.Source.Search)(using ReadTx): Either[Problems, Vector[Passage]] =
    Citekey.lift.parsed(citekey).toOption.fold[Either[Problems, Vector[Passage]]](Right(Vector.empty)) { library =>
      for
        body <- sources.body(library)
        found <- Passages.found(
          citekey = library,
          body = body,
          asked = Passages.Asked(
            query = Passages.Query.lift.carried(search.query),
            form = search.regex match
              case Passage.Source.Search.Regex.Pattern => Passages.Form.Pattern
              case Passage.Source.Search.Regex.Literal => Passages.Form.Literal,
            shown = Some(Passages.Count.lift.carried(search.limit)),
            context = Some(Body.Length.lift.carried(search.context))
          ),
          limits = Passages.Limits(
            shown = Passages.Count.lift.carried(search.limit),
            maxShown = Passages.Count.lift.carried(search.limit),
            context = Body.Length.lift.carried(search.context),
            maxContext = Body.Length.lift.carried(search.context),
            maxMatches = Passages.Count.lift.carried(search.maxMatches),
            time = Passages.Millis.lift.carried(search.timeoutMs)
          ),
          clock = clock
        )
      yield found.shown.map { passage =>
        Passage(
          offset = Passage.Offset.lift.carried(passage.from),
          text = Passage.Text.lift.carried(passage.text),
          matches = passage.spans.map(span =>
            Passage.Match(
              start = Passage.Match.Start.lift.carried(span.start),
              end = Passage.Match.End.lift.carried(span.end)
            )
          )
        )
      }
    }
