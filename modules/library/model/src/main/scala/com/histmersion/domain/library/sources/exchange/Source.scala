package com.histmersion
package domain.library.sources.exchange

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.ingest.Upload
import domain.library.sources.Source as LibrarySource
import util.data.exchange.{Bundle, Fingerprint, Span}
import util.identity.{Origin, Record}

import hearth.kindlings.optics.syntax.*

final case class Source(
    uid: Id[Record],
    origin: Id[Origin],
    citekey: Citekey,
    title: LibrarySource.Title,
    authors: Vector[LibrarySource.Author],
    doi: Option[LibrarySource.Doi],
    year: Option[Year],
    venue: Option[LibrarySource.Venue],
    status: LibrarySource.Status,
    topics: Vector[LibrarySource.Topic],
    regions: Vector[LibrarySource.Region],
    tags: Vector[LibrarySource.Tag],
    period: Option[Span],
    summary: Option[LibrarySource.Summary],
    notes: Option[LibrarySource.Notes],
    provenance: Option[LibrarySource.Provenance],
    citedByCount: Option[LibrarySource.Count],
    influentialCitations: Option[LibrarySource.Count],
    addedDate: LibrarySource.Added,
    bodySha256: Option[Bundle.Digest],
    originalSha256: Option[Bundle.Digest],
    originalExt: Option[Source.Extension],
    updatedAt: Bundle.Time,
    isbns: Vector[LibrarySource.Isbn],
    creator: Creator
):
  def keys: Source.Keys = Source.Keys(
    doi = doi.flatMap(_.normalized),
    original = originalSha256,
    isbns = isbns.flatMap(LibrarySource.Isbn.isbn13).toSet,
    title = Fingerprint.of(Fingerprint.Text.lift.carried(title))
  )

  def strongKeys(incoming: Source): Set[Source.Key] =
    val ours = keys
    val theirs = incoming.keys
    Set(
      Option.when(ours.doi.isDefined && ours.doi == theirs.doi)(Source.Key.Doi),
      Option.when(ours.original.isDefined && ours.original == theirs.original)(Source.Key.Original),
      Option.when(ours.isbns.intersect(theirs.isbns).nonEmpty)(Source.Key.Isbn)
    ).flatten

  def folded(incoming: Source, citekey: Citekey, decisions: Source.Decisions): Source =
    def pick[A](decision: Source.Side, automatic: => A, ours: => A, theirs: => A): A = decision match
      case Source.Side.Automatic => automatic
      case Source.Side.Ours      => ours
      case Source.Side.Theirs    => theirs
    val selectedBody = decisions.body == Source.Side.Theirs || bodySha256.isEmpty
    val mergedSpan = period
      .zip(incoming.period)
      .map { (ours, theirs) =>
        decisions.period match
          case Source.Period.Ours   => ours
          case Source.Period.Theirs => theirs
          case Source.Period.Hull   => ours.hull(theirs)
      }
      .orElse(period)
      .orElse(incoming.period)
    val selectedStatus =
      if status == LibrarySource.Status.Unassessed then incoming.status
      else if incoming.status == LibrarySource.Status.Unassessed then status
      else pick(decisions.status, automatic = status, ours = status, theirs = incoming.status)
    val selectedTitle = LibrarySource.Title.lift.carried(
      Fingerprint.Text.richer(Fingerprint.Text.lift.carried(title), Fingerprint.Text.lift.carried(incoming.title))
    )
    this
      .modify(_.citekey)
      .setTo(citekey)
      .modify(_.title)
      .setTo(pick(decisions.title, automatic = selectedTitle, ours = title, theirs = incoming.title))
      .modify(_.authors)
      .setTo(
        pick(
          decisions.authors,
          automatic = Source.authors(ours = authors, theirs = incoming.authors),
          ours = authors,
          theirs = incoming.authors
        )
      )
      .modify(_.doi)
      .setTo(
        pick(
          decisions.doi,
          automatic = doi.orElse(incoming.doi),
          ours = doi.orElse(incoming.doi),
          theirs = incoming.doi.orElse(doi)
        )
      )
      .modify(_.year)
      .setTo(
        pick(
          decisions.year,
          automatic = year.orElse(incoming.year),
          ours = year.orElse(incoming.year),
          theirs = incoming.year.orElse(year)
        )
      )
      .modify(_.venue)
      .setTo(Source.venue(ours = venue, theirs = incoming.venue))
      .modify(_.status)
      .setTo(selectedStatus)
      .modify(_.topics)
      .setTo(
        Fingerprint.Text
          .names(
            left = topics.map(Fingerprint.Text.lift.carried(_)),
            right = incoming.topics.map(Fingerprint.Text.lift.carried(_))
          )
          .map(LibrarySource.Topic.lift.carried(_))
      )
      .modify(_.regions)
      .setTo(
        Fingerprint.Text
          .names(
            left = regions.map(Fingerprint.Text.lift.carried(_)),
            right = incoming.regions.map(Fingerprint.Text.lift.carried(_))
          )
          .map(LibrarySource.Region.lift.carried(_))
      )
      .modify(_.tags)
      .setTo(
        Fingerprint.Text
          .tags(
            left = tags.map(Fingerprint.Text.lift.carried(_)),
            right = incoming.tags.map(Fingerprint.Text.lift.carried(_))
          )
          .map(LibrarySource.Tag.lift.carried(_))
      )
      .modify(_.period)
      .setTo(mergedSpan)
      .modify(_.summary)
      .setTo(
        Source
          .prose(
            ours = summary.map(Fingerprint.Text.lift.carried(_)),
            theirs = incoming.summary.map(Fingerprint.Text.lift.carried(_)),
            decisions.summary
          )
          .map(LibrarySource.Summary.lift.carried(_))
      )
      .modify(_.notes)
      .setTo(
        Source
          .prose(
            ours = notes.map(Fingerprint.Text.lift.carried(_)),
            theirs = incoming.notes.map(Fingerprint.Text.lift.carried(_)),
            decisions.notes
          )
          .map(LibrarySource.Notes.lift.carried(_))
      )
      .modify(_.provenance)
      .setTo(provenance.orElse(incoming.provenance))
      .modify(_.citedByCount)
      .setTo(Source.maximum(ours = citedByCount, theirs = incoming.citedByCount))
      .modify(_.influentialCitations)
      .setTo(Source.maximum(ours = influentialCitations, theirs = incoming.influentialCitations))
      .modify(_.addedDate)
      .setTo(if summon[Ordering[LibrarySource.Added]].lt(incoming.addedDate, addedDate) then incoming.addedDate
      else addedDate)
      .modify(_.bodySha256)
      .setTo(if selectedBody then incoming.bodySha256 else bodySha256)
      .modify(_.originalSha256)
      .setTo(if selectedBody then incoming.originalSha256.orElse(originalSha256)
      else originalSha256.orElse(incoming.originalSha256))
      .modify(_.originalExt)
      .setTo(if selectedBody then incoming.originalExt.orElse(originalExt)
      else originalExt.orElse(incoming.originalExt))
      .modify(_.isbns)
      .setTo(
        Fingerprint.Text
          .names(
            left = isbns.map(Fingerprint.Text.lift.carried(_)),
            right = incoming.isbns.map(Fingerprint.Text.lift.carried(_))
          )
          .map(LibrarySource.Isbn.lift.carried(_))
          .sorted
      )

object Source:
  export Upload.Extension

  final case class Keys(
      doi: Option[LibrarySource.Doi],
      original: Option[Bundle.Digest],
      isbns: Set[LibrarySource.Isbn],
      title: Option[Fingerprint]
  )

  enum Key derives CanEqual:
    case Doi, Original, Isbn

  def candidates(local: Vector[Source], incoming: Source): Vector[Source] =
    local
      .filter(source =>
        source.strongKeys(incoming).nonEmpty ||
          source.keys.title.isDefined && source.keys.title == incoming.keys.title
      )
      .sortWith { (a, b) =>
        val label = summon[Ordering[Citekey]].compare(a.citekey, b.citekey)
        label < 0 || (label == 0 && a.uid.precedes(b.uid))
      }

  enum Side derives CanEqual:
    case Automatic, Ours, Theirs

  enum Prose derives CanEqual:
    case Ours, Theirs, Concat

  enum Period derives CanEqual:
    case Ours, Theirs, Hull

  final case class Decisions(
      title: Side = Side.Automatic,
      authors: Side = Side.Automatic,
      doi: Side = Side.Automatic,
      year: Side = Side.Automatic,
      status: Side = Side.Automatic,
      summary: Prose = Prose.Ours,
      notes: Prose = Prose.Ours,
      period: Period = Period.Ours,
      body: Side = Side.Ours
  )

  private def prose(
      ours: Option[Fingerprint.Text],
      theirs: Option[Fingerprint.Text],
      decision: Prose
  ): Option[Fingerprint.Text] =
    val left = ours.flatMap(Fingerprint.Text.present)
    val right = theirs.flatMap(Fingerprint.Text.present)
    left.zip(right).filter((a, b) => a != b) match
      case Some((a, b)) =>
        decision match
          case Prose.Ours   => ours
          case Prose.Theirs => theirs
          case Prose.Concat => Some(Fingerprint.Text.concatenated(left = a, right = b))
      case None => left.orElse(right)

  private def venue(
      ours: Option[LibrarySource.Venue],
      theirs: Option[LibrarySource.Venue]
  ): Option[LibrarySource.Venue] =
    val left = ours.flatMap(_.present)
    val right = theirs.flatMap(_.present)
    left
      .zip(right)
      .filter((a, b) =>
        Fingerprint.of(Fingerprint.Text.lift.carried(a)) == Fingerprint.of(Fingerprint.Text.lift.carried(b))
      ) match
      case Some((a, b)) =>
        Some(
          LibrarySource.Venue.lift.carried(
            Fingerprint.Text.richer(Fingerprint.Text.lift.carried(a), Fingerprint.Text.lift.carried(b))
          )
        )
      case None => left.orElse(right)

  private def maximum(
      ours: Option[LibrarySource.Count],
      theirs: Option[LibrarySource.Count]
  ): Option[LibrarySource.Count] =
    ours.zip(theirs).map((a, b) => summon[Ordering[LibrarySource.Count]].max(a, b)).orElse(ours).orElse(theirs)

  private def authors(
      ours: Vector[LibrarySource.Author],
      theirs: Vector[LibrarySource.Author]
  ): Vector[LibrarySource.Author] =
    Fingerprint.Text
      .authors(left = ours.map(Fingerprint.Text.lift.carried(_)), right = theirs.map(Fingerprint.Text.lift.carried(_)))
      .map(LibrarySource.Author.lift.carried(_))
