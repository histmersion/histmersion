package com.histmersion
package domain.library.notes

import domain.kernel.geo.{Latitude, LatLon, Longitude}
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.kernel.time.{Period, Year}
import domain.library.Citekey
import domain.library.citations.{Edge, Neighbor}
import domain.library.findings.Finding
import domain.library.sources.{Body, Import, Put, Source}
import kernel.{Newtype, Refusal}
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

final case class SourceNote(
    source: Source,
    findings: Vector[Finding],
    supersededBy: Option[Edge.Name],
    outgoing: Vector[Edge.Outgoing],
    body: Option[Source.Notes]
):
  def unexpressed(written: SourceNote.Text): Vector[Edge.Outgoing] =
    val recovered = Linked
      .of(source.citekey, Some(Source.Notes.lift.carried(written)), source.topics, supersededBy, Vector.empty)
      .edges
      .map(edge => Edge.Outgoing(to = edge.to, kind = edge.kind))
      .toSet
    outgoing.filterNot(recovered.contains)

object SourceNote:
  type Text = Text.T
  object Text extends Newtype[String, Pure]

  trait Format:
    def written(note: SourceNote): Text
    def read(text: Text): Option[Read]

  def of(source: Source, findings: Vector[Finding], neighbors: Vector[Neighbor]): SourceNote =
    SourceNote(
      source = source,
      findings = Finding.Id.numbered(findings),
      supersededBy = neighbors.collectFirst {
        case neighbor if neighbor.direction == Neighbor.Direction.Out && neighbor.kind == Edge.Kind.SupersededBy =>
          neighbor.other.name
      },
      outgoing = neighbors.collect {
        case neighbor if neighbor.direction == Neighbor.Direction.Out =>
          Edge.Outgoing(to = neighbor.other.name, kind = neighbor.kind)
      },
      body = source.notes.flatMap(_.trimmed)
    )

  final case class Read(
      citekey: Option[Read.Name],
      title: Option[Source.Title],
      authors: Vector[Source.Author],
      doi: Option[Source.Doi],
      year: Option[Read.Number],
      venue: Option[Source.Venue],
      provenance: Option[Source.Provenance],
      calibre: Option[Source.CalibreId],
      status: Option[Source.Status],
      supersededBy: Option[Edge.Name],
      relations: Vector[Read.Related],
      topics: Vector[Source.Topic],
      regions: Vector[Source.Region],
      tags: Vector[Source.Tag],
      period: Read.Span,
      citedBy: Option[Source.Count],
      influential: Option[Source.Count],
      summary: Option[Source.Summary],
      findings: Vector[Read.Noted],
      body: Option[Source.Notes]
  ):
    def imported(
        text: Text,
        asked: Option[Read.Name],
        scan: Option[Body.Text],
        edited: Option[Import.Edited]
    ): Either[Problems, Import] =
      val named = citekey.orElse(asked.flatMap(_.present))
      for
        name <- named.toRight(NonEmptyVector.one(Problem.Unnamed))
        key <- Citekey.lift.parsed(name).left.map(Read.refused)
        published <- Read.years(year)
        span <- period.period
        found <- Read.all(findings.map(_.input))
        kept <- Read.kept(relations)
      yield
        val linked = Linked.of(key, Some(Source.Notes.lift.carried(text)), topics, supersededBy, kept)
        val heading = title.getOrElse(Source.Title.lift.carried(asked.getOrElse(Read.Name(""))))
        Import(
          citekey = key,
          put = Put(
            title = heading,
            authors = authors,
            doi = doi,
            year = published,
            venue = venue,
            status = status,
            topics = linked.topics,
            regions = regions,
            tags = tags,
            period = span,
            summary = summary,
            body = scan.map(_.normalized(heading)),
            notes = body,
            citedBy = citedBy,
            influential = influential,
            provenance = provenance,
            calibre = calibre,
            findings = found,
            edges = linked.edges
          ),
          edited = edited,
          numbered = findings.map(_.id)
        )

  object Read:
    type Name = Name.T
    object Name extends Newtype[String, Pure]:
      extension (name: Name) def present: Option[Name] = Option.when(unwrap(name).trim.nonEmpty)(name)

    type Number = Number.T
    object Number extends Newtype[Long, Pure]

    type Degrees = Degrees.T
    object Degrees extends Newtype[Double, Pure]

    final case class Span(start: Option[Number], end: Option[Number]):
      def period: Either[Problems, Option[Period]] = (start, end) match
        case (Some(first), Some(last)) =>
          for
            from <- Year.lift.parsed(first).left.map(refused)
            to <- Year.lift.parsed(last).left.map(refused)
            spanned <-
              if from.follows(to) then Period.from(start = to, end = from) else Period.from(start = from, end = to)
          yield Some(spanned)
        case (Some(_), None) | (None, Some(_)) => Left(NonEmptyVector.one(Problem.OpenPeriod))
        case (None, None)                      => Right(None)

    final case class Noted(
        id: Option[Finding.Id],
        claim: Option[Finding.Claim],
        region: Option[Finding.Region],
        latitude: Option[Degrees],
        longitude: Option[Degrees],
        period: Span,
        periodName: Option[Finding.PeriodName],
        tags: Vector[Finding.Tag],
        confidence: Option[Finding.Confidence],
        significance: Option[Finding.Significance]
    ):
      def input: Either[Problems, Finding.Input] =
        for
          span <- period.period
          point <- (latitude, longitude) match
            case (Some(north), Some(east)) =>
              for
                lat <- Latitude.lift.parsed(north).left.map(refused)
                lon <- Longitude.lift.parsed(east).left.map(refused)
              yield Some(LatLon(lat, lon))
            case _ => Right(None)
        yield Finding.Input(
          claim = claim.getOrElse(Finding.Claim("")),
          region = region,
          point = point,
          period = span,
          periodName = periodName,
          tags = tags,
          confidence = confidence,
          significance = significance
        )

    final case class Related(kind: Option[Edge.Kind], to: Option[Edge.Name])

    private[notes] def kept(relations: Vector[Related]): Either[Problems, Vector[Edge.Input]] =
      val read = relations.map(related =>
        (related.kind, related.to.flatMap(_.present)) match
          case (Some(kind), Some(to)) => Right(Edge.Input(to = to, kind = kind, from = None))
          case _                      => Left(Problem.Unrelated)
      )
      val (refusals, edges) = read.partitionMap(identity)
      NonEmptyVector.from(refusals).toLeft(edges)

    private[notes] def refused[T](refusal: Refusal[T]): Problems =
      NonEmptyVector.one(Problem.Malformed(refusal.newtype))

    private[notes] def years(year: Option[Number]): Either[Problems, Option[Year]] =
      year.fold[Either[Problems, Option[Year]]](Right(None))(number =>
        Year.lift.parsed(number).map(Some(_)).left.map(refused)
      )

    private[notes] def all(
        inputs: Vector[Either[Problems, Finding.Input]]
    ): Either[Problems, Vector[Finding.Input]] =
      val (refusals, read) = inputs.partitionMap(identity)
      NonEmptyVector.from(refusals.flatMap(_.toVector)).toLeft(read)

  enum Problem extends KernelProblem derives CanEqual:
    case Unframed
    case Unnamed
    case Malformed(newtype: Newtype.Name)
    case Unrelated
    case OpenPeriod

    def outcome: Outcome = this match
      case Unframed     => Outcome.Usage
      case Unnamed      => Outcome.Usage
      case Malformed(_) => Outcome.Usage
      case Unrelated    => Outcome.Usage
      case OpenPeriod   => Outcome.Usage
