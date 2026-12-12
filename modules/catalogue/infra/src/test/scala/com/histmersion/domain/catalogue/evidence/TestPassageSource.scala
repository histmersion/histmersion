package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.evidence.passages.Passage
import domain.catalogue.events.Event
import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.rows
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

object TestPassageSource:
  def texts: Map[Event.Citekey, String] = Map(
    Event.Citekey("zzhill1990_battle") -> "Long after, in 1290 BCE, The Zzmarch war ended below the walls.",
    Event.Citekey("zzvolc2004_ash") -> "Ash fell over Zzport for days."
  )

  def broken: Event.Citekey = Event.Citekey("zzbroken")

  def found(citekey: Event.Citekey, search: Passage.Source.Search): Vector[Passage] =
    texts.get(citekey).toVector.flatMap { text =>
      val matches = Passage.Source.Search.Query
        .rawOf(search.query)
        .r
        .findAllMatchIn(text)
        .map(hit => Passage.Match(Passage.Match.Start.at(hit.start), Passage.Match.End.at(hit.end)))
        .toVector
      Option.when(matches.nonEmpty)(Passage(Passage.Offset.at(0), Passage.Text.of(text), matches)).toVector
    }

  def postgres: Passage.Source = new Passage.Source:
    def canonical(citekey: Event.Citekey)(using ReadTx): Either[Problems, Option[Event.Citekey]] =
      sql"""SELECT s.citekey, s.citekey, 0 FROM sources s WHERE s.citekey = $citekey
            UNION ALL
            SELECT a.alias, a.citekey, 1 FROM source_aliases a WHERE a.alias = $citekey"""
        .query[(Event.Citekey, Event.Citekey, Int)]
        .rows
        .map(_.minByOption(_._3).map(_._2))
    def naming(name: Passage.Source.Name, limit: Passage.Source.Limit)(using
        ReadTx
    ): Either[Problems, Vector[Event.Citekey]] = Right(Vector.empty)
    def find(citekey: Event.Citekey, search: Passage.Source.Search)(using
        ReadTx
    ): Either[Problems, Vector[Passage]] =
      if citekey == broken then Left(NonEmptyVector.one(Event.Problem.Missing(Event.Id("zz_unreadable_text"))))
      else Right(found(citekey, search))
