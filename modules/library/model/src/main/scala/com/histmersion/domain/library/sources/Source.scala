package com.histmersion.domain.library.sources

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.database.ReadTx
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.domain.kernel.time.{Period, Year}
import com.histmersion.domain.library.Citekey
import com.histmersion.kernel.Newtype
import com.histmersion.util.identity.{Origin, Record}
import io.github.iltotore.iron.constraint.any.Pure
import java.time.{Instant, LocalDate}

final case class Source(
    citekey: Citekey,
    uid: Id[Record],
    title: Source.Title,
    authors: Vector[Source.Author],
    doi: Option[Source.Doi],
    year: Option[Year],
    venue: Option[Source.Venue],
    status: Source.Status,
    topics: Vector[Source.Topic],
    regions: Vector[Source.Region],
    tags: Vector[Source.Tag],
    period: Option[Period],
    citedBy: Option[Source.Count],
    influential: Option[Source.Count],
    summary: Option[Source.Summary],
    notes: Option[Source.Notes],
    provenance: Option[Source.Provenance],
    calibre: Option[Source.CalibreId],
    sha256: Option[Source.Sha256],
    licence: Option[Source.Licence],
    added: Source.Added,
    updated: Source.Time,
    creator: Creator,
    origin: Id[Origin]
)

object Source:
  type Title = Title.T
  object Title extends Newtype[String, Pure]

  type Author = Author.T
  object Author extends Newtype[String, Pure]

  type Doi = Doi.T
  object Doi extends Newtype[String, Pure]

  type Venue = Venue.T
  object Venue extends Newtype[String, Pure]

  type Topic = Topic.T
  object Topic extends Newtype[String, Pure]

  type Region = Region.T
  object Region extends Newtype[String, Pure]

  type Tag = Tag.T
  object Tag extends Newtype[String, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]

  type Summary = Summary.T
  object Summary extends Newtype[String, Pure]

  type Notes = Notes.T
  object Notes extends Newtype[String, Pure]

  type Provenance = Provenance.T
  object Provenance extends Newtype[String, Pure]

  type CalibreId = CalibreId.T
  object CalibreId extends Newtype[String, Pure]

  type Sha256 = Sha256.T
  object Sha256 extends Newtype[String, Pure]

  type Licence = Licence.T
  object Licence extends Newtype[String, Pure]

  type Added = Added.T
  object Added extends Newtype[LocalDate, Pure]

  type Time = Time.T
  object Time extends Newtype[Instant, Pure]

  enum Status derives CanEqual:
    case Foundational, Current, Contested, Superseded, Debunked, Retracted, Unassessed

  enum Problem extends KernelProblem derives CanEqual:
    case Missing(citekey: Citekey)

    def outcome: Outcome = this match
      case Missing(_) => Outcome.NotFound

  final case class Alias(former: Citekey, current: Citekey)

  trait Repository:
    def find(citekey: Citekey)(using ReadTx): Either[Problems, Option[Source]]
    def renamed(former: Citekey)(using ReadTx): Either[Problems, Option[Citekey]]
    def body(citekey: Citekey)(using ReadTx): Either[Problems, Body]
    def citekeys(using ReadTx): Either[Problems, Vector[Citekey]]
    def aliases(using ReadTx): Either[Problems, Vector[Alias]]
