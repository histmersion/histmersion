package com.histmersion
package api.library.sources

import api.catalogue.pictures.CardPicture
import api.kernel.creator.Creation
import api.kernel.time.Year
import api.library.Citekey
import api.library.findings.Finding
import api.library.formatting.FormatIssue
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Instant, LocalDate}
import java.util.UUID

object Source:
  type Title = Title.T
  object Title extends Newtype[String, Pure]

  enum Status derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("foundational") case Foundational
    @named("current") case Current
    @named("contested") case Contested
    @named("superseded") case Superseded
    @named("debunked") case Debunked
    @named("retracted") case Retracted
    @named("unassessed") case Unassessed

  final case class Shown(
      source: Detail,
      findings: Vector[Finding],
      formatting: Vector[FormatIssue],
      illustration: Option[CardPicture]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Detail(
      citekey: Citekey,
      uid: Uid,
      title: Title,
      authors: Vector[Author],
      doi: Option[Doi],
      year: Option[Year],
      venue: Option[Venue],
      status: Status,
      topics: Vector[Topic],
      regions: Vector[Region],
      tags: Vector[Tag],
      periodStart: Option[Year],
      periodEnd: Option[Year],
      summary: Option[Summary],
      notes: Option[Notes],
      provenance: Option[Provenance],
      ocrMarkdown: Option[Scan],
      creator: Creation,
      createdAt: Added,
      updatedAt: At,
      origin: Origin
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  export api.library.sources.{Delete, Deletion, Import, Imported, Patch, Put, Rename, Renamed}

  type Count = Count.T
  object Count extends Newtype[Int, Pure]

  type CalibreId = CalibreId.T
  object CalibreId extends Newtype[String, Pure]

  type Strict = Strict.T
  object Strict extends Newtype[Boolean, Pure]

  type WithBody = WithBody.T
  object WithBody extends Newtype[Boolean, Pure]

  type Uid = Uid.T
  object Uid extends Newtype[UUID, Pure]

  type Origin = Origin.T
  object Origin extends Newtype[UUID, Pure]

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

  type Summary = Summary.T
  object Summary extends Newtype[String, Pure]

  type Notes = Notes.T
  object Notes extends Newtype[String, Pure]

  type Provenance = Provenance.T
  object Provenance extends Newtype[String, Pure]

  type Scan = Scan.T
  object Scan extends Newtype[String, Pure]

  type Added = Added.T
  object Added extends Newtype[LocalDate, Pure]

  type At = At.T
  object At extends Newtype[Instant, Pure]
