package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.evidence.passages.Passage
import domain.catalogue.events.Event
import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.rows

import com.augustnagro.magnum.sql

object TestPassageSource:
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
    ): Either[Problems, Vector[Passage]] = Right(Vector.empty)
