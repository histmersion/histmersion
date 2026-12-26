package com.histmersion
package domain.library.sources

import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.kernel.time.{Period, Year}
import domain.library.Citekey
import domain.library.citations.Edge
import domain.library.findings.Finding
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

final case class Patch(
    metadata: Patch.Metadata,
    summary: Option[Source.Summary],
    body: Option[Body.Text],
    notes: Option[Source.Notes],
    topics: Option[Vector[Source.Topic]],
    regions: Option[Vector[Source.Region]],
    period: Patch.Edit[Period],
    tags: Option[Patch.Tags],
    findings: Option[Patch.Findings],
    edges: Option[Patch.Edges],
    expected: Option[Source.Time]
):
  def written(
      existing: Source,
      stored: Vector[Edge.Outgoing],
      named: Citekey,
      at: Source.Time
  ): Either[Problems, Patch.Written] =
    for
      _ <- Patch.unchanged(existing, expected)
      _ <- metadata.consistent
      outgoing <- edges.fold[Either[Problems, Vector[Edge.Outgoing]]](Right(stored))(
        _.applied(citekey = existing.citekey, named = named, stored)
      )
      source <- applied(existing, outgoing.map(_.kind).toSet, at)
    yield Patch.Written(source, outgoing)

  def applied(existing: Source, outgoing: Set[Edge.Kind], at: Source.Time): Either[Problems, Source] =
    for
      _ <- Patch.unchanged(existing, expected)
      _ <- metadata.consistent
      status = metadata.status.getOrElse(existing.status)
      _ <- Patch.linked(existing.citekey, status, outgoing)
    yield existing
      .modify(_.title)
      .setTo(metadata.title.getOrElse(existing.title))
      .modify(_.authors)
      .setTo(metadata.authors.getOrElse(existing.authors))
      .modify(_.year)
      .setTo(metadata.kept(Patch.Field.Year, metadata.year.map(Some(_)), existing.year))
      .modify(_.venue)
      .setTo(metadata.kept(Patch.Field.Venue, metadata.venue.map(_.present), existing.venue))
      .modify(_.doi)
      .setTo(metadata.kept(Patch.Field.Doi, metadata.doi.map(_.present), existing.doi))
      .modify(_.status)
      .setTo(status)
      .modify(_.provenance)
      .setTo(metadata.kept(Patch.Field.Provenance, metadata.provenance.map(Some(_)), existing.provenance))
      .modify(_.calibre)
      .setTo(metadata.kept(Patch.Field.CalibreId, metadata.calibre.map(_.numeric), existing.calibre))
      .modify(_.summary)
      .setTo(summary.orElse(existing.summary))
      .modify(_.notes)
      .setTo(notes.orElse(existing.notes))
      .modify(_.topics)
      .setTo(topics.getOrElse(existing.topics))
      .modify(_.regions)
      .setTo(regions.getOrElse(existing.regions))
      .modify(_.tags)
      .setTo(tags.fold(existing.tags)(_.applied(existing.tags)))
      .modify(_.period)
      .setTo(period.applied(existing.period))
      .modify(_.updated)
      .setTo(at)

object Patch:
  def empty: Patch = Patch(
    metadata = Metadata.unchanged,
    summary = None,
    body = None,
    notes = None,
    topics = None,
    regions = None,
    period = Edit.Kept,
    tags = None,
    findings = None,
    edges = None,
    expected = None
  )

  enum Edit[+A] derives CanEqual:
    case Kept
    case Replaced(value: A)
    case Cleared

    def applied[B >: A](current: Option[B]): Option[B] = this match
      case Kept            => current
      case Replaced(value) => Some(value)
      case Cleared         => None

  enum Field derives CanEqual:
    case Year, Venue, Doi, Provenance, CalibreId

  final case class Metadata(
      title: Option[Source.Title],
      authors: Option[Vector[Source.Author]],
      year: Option[Year],
      venue: Option[Source.Venue],
      doi: Option[Source.Doi],
      status: Option[Source.Status],
      provenance: Option[Source.Provenance],
      calibre: Option[Source.CalibreId],
      clear: Set[Field]
  ):
    def consistent: Either[Problems, Unit] =
      val both = Field.values.toVector.filter(field => clear.contains(field) && asks(field))
      NonEmptyVector
        .from(both)
        .map(fields => NonEmptyVector.one(Problem.ClearedAndSet(fields)))
        .toLeft(())
        .flatMap(_ =>
          calibre.filter(_.numeric.isEmpty).map(id => NonEmptyVector.one(Problem.CalibreNotNumeric(id))).toLeft(())
        )

    private def asks(field: Field): Boolean = field match
      case Field.Year       => year.isDefined
      case Field.Venue      => venue.isDefined
      case Field.Doi        => doi.isDefined
      case Field.Provenance => provenance.isDefined
      case Field.CalibreId  => calibre.isDefined

    private[sources] def kept[A](field: Field, asked: Option[Option[A]], current: Option[A]): Option[A] =
      if clear.contains(field) then None else asked.getOrElse(current)

  object Metadata:
    def unchanged: Metadata =
      Metadata(
        title = None,
        authors = None,
        year = None,
        venue = None,
        doi = None,
        status = None,
        provenance = None,
        calibre = None,
        clear = Set.empty
      )

  final case class Tags(add: Vector[Source.Tag], remove: Vector[Source.Tag], replace: Option[Vector[Source.Tag]]):
    def applied(current: Vector[Source.Tag]): Vector[Source.Tag] =
      val removed = remove.toSet
      (replace.getOrElse(current).filterNot(removed) ++ add.filterNot(removed)).distinct

  final case class Findings(
      add: Vector[Finding.Input],
      remove: Vector[Finding.Id],
      replace: Option[Vector[Finding.Input]]
  ):
    def applied(citekey: Citekey, current: Vector[Finding]): Finding.Replaced =
      val removed = remove.toSet
      val named = current.map(_.id).toSet ++ removed
      replace match
        case Some(inputs) =>
          val kept = Finding.Numbered.of(citekey, inputs).filterNot(numbered => removed.contains(numbered.id))
          Finding.Replaced(
            kept = Vector.empty,
            written = kept ++ Finding.Numbered.added(citekey, named ++ kept.map(_.id), add)
          )
        case None =>
          val kept = current.filterNot(finding => removed.contains(finding.id))
          Finding.Replaced(kept = kept, written = Finding.Numbered.added(citekey, named, add))

  final case class Edges(add: Vector[Edge.Input], remove: Vector[Edge.Input]):
    def applied(
        citekey: Citekey,
        named: Citekey,
        stored: Vector[Edge.Outgoing]
    ): Either[Problems, Vector[Edge.Outgoing]] =
      val accepted = Set(citekey, named).map(Edge.Name.of)
      for
        removed <- Edge.Input.outgoing(accepted = accepted, inputs = remove, part = Edge.Part.Removed)
        wanted <- Edge.Input.outgoing(accepted = accepted, inputs = add, part = Edge.Part.Added)
        added <- Edge.Outgoing.distinct(citekey, Set(Edge.Name.of(citekey)), wanted)
      yield
        val gone = removed.toSet
        (stored.filterNot(gone) ++ added.filterNot(gone)).distinct

  final case class Written(source: Source, outgoing: Vector[Edge.Outgoing])

  enum Problem extends KernelProblem derives CanEqual:
    case Stale(citekey: Citekey, expected: Source.Time)
    case ClearedAndSet(fields: NonEmptyVector[Field])
    case SupersededUnlinked(citekey: Citekey)
    case CalibreNotNumeric(calibre: Source.CalibreId)

    def outcome: Outcome = this match
      case Stale(_, _)           => Outcome.Conflict
      case ClearedAndSet(_)      => Outcome.Usage
      case CalibreNotNumeric(_)  => Outcome.Usage
      case SupersededUnlinked(_) => Outcome.Usage

  private def unchanged(existing: Source, expected: Option[Source.Time]): Either[Problems, Unit] =
    expected match
      case Some(time) if time != existing.updated =>
        Left(NonEmptyVector.one(Problem.Stale(existing.citekey, time)))
      case _ => Right(())

  private def linked(citekey: Citekey, status: Source.Status, outgoing: Set[Edge.Kind]): Either[Problems, Unit] =
    if status == Source.Status.Superseded && !outgoing.contains(Edge.Kind.SupersededBy) then
      Left(NonEmptyVector.one(Problem.SupersededUnlinked(citekey)))
    else Right(())
