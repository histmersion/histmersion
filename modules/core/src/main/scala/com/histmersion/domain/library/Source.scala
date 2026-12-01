package com.histmersion
package domain.library

import com.histmersion.{Ascii, WireEnumValues}
import com.histmersion.domain.{AuthorName, ListEdit, Title}
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.problem.Problem
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.any.Pure
import scala.annotation.tailrec
import com.histmersion.lint.{tolerated, LintRule}

final case class Source(
    citekey: Citekey,
    title: Title,
    authors: List[AuthorName],
    doi: Option[Doi],
    year: Option[Year],
    venue: Option[Source.Venue],
    status: Source.Status,
    topics: List[Source.Topics],
    regions: List[Source.Regions],
    tags: List[Source.Tags],
    period: Option[Period],
    summary: Option[Source.Summary],
    citedByCount: Option[Source.CitedByCount],
    influentialCitations: Option[Source.InfluentialCitations],
    provenance: Option[Source.Provenance],
    calibreId: Option[Source.CalibreId],
    ocrMarkdown: Option[Source.OcrMarkdown] = None,
    findings: List[Source.Finding] = Nil,
    edges: List[Edge] = Nil,
    notes: Option[Source.Notes] = None,
    updatedAt: Option[Source.UpdatedAt] = None
) derives CanEqual:

  def precondition(patch: Source.Patch): Either[Problem, Unit] =
    patch.ifUpdatedAt match
      case None       => Right(())
      case Some(want) =>
        val actual = updatedAt.getOrElse(Source.UpdatedAt(""))
        if want == actual then Right(())
        else
          Left(
            Problem.Conflict.Stale(
              Problem.TypeName.of(Citekey),
              Problem.Raw.of(citekey),
              Problem.Conflict.Stamp.of(want),
              Problem.Conflict.Stamp.of(actual)
            )
          )

  def applyPatch(patch: Source.Patch): Either[Source.Refusal, Source] =
    val meta = patch.metadata.getOrElse(Source.Patch.Metadata())
    def cleared(f: Source.Patch.Metadata.Field) = meta.clear.contains(f)
    for
      _ <- Source.refused(precondition(patch))
      newPeriod <- patch.period.fold[Either[Source.Refusal, Option[Period]]](Right(period))(p =>
        Source
          .periodOf(Some(p.start), Some(p.end), Problem.Field("source"))
          .left
          .map(Source.Refusal(_, Some(Source.Refusal.Part.Period)))
      )
      newFindings <- patch.findings.fold[Either[Source.Refusal, List[Source.Finding]]](Right(findings))(fp =>
        Source.refused(Source.findingsPatched(citekey, findings, fp))
      )
      relinked <- Source.refused(Source.metadataChecked(meta))
      newEdges <- patch.edges.fold[Either[Source.Refusal, List[Edge]]](Right(edges))(e =>
        Source.refused(Source.edgesPatched(citekey, edges, e))
      )
      newStatus = meta.status.getOrElse(status)
      _ <- Source.superseding(newStatus, newEdges).left.map(Source.Refusal(_, Some(Source.Refusal.Part.Status)))
    yield this
      .modify(_.title)
      .setTo(meta.title.getOrElse(title))
      .modify(_.authors)
      .setTo(meta.authors.getOrElse(authors))
      .modify(_.year)
      .setTo(if cleared(Source.Patch.Metadata.Field.Year) then None else meta.year.orElse(year))
      .modify(_.venue)
      .setTo(if cleared(Source.Patch.Metadata.Field.Venue) then None else meta.venue.fold(venue)(_.trimmed))
      .modify(_.doi)
      .setTo(if cleared(Source.Patch.Metadata.Field.Doi) then None else meta.doi.fold(doi)(_.trimmed))
      .modify(_.status)
      .setTo(newStatus)
      .modify(_.summary)
      .setTo(patch.summary.orElse(summary))
      .modify(_.ocrMarkdown)
      .setTo(patch.body.orElse(ocrMarkdown))
      .modify(_.notes)
      .setTo(patch.notes.orElse(notes))
      .modify(_.topics)
      .setTo(patch.topics.getOrElse(topics))
      .modify(_.regions)
      .setTo(patch.regions.getOrElse(regions))
      .modify(_.tags)
      .setTo(patch.tags.fold(tags)(_.applyTo(tags)))
      .modify(_.period)
      .setTo(newPeriod)
      .modify(_.findings)
      .setTo(newFindings)
      .modify(_.edges)
      .setTo(newEdges)
      .modify(_.provenance)
      .setTo(if cleared(Source.Patch.Metadata.Field.Provenance) then None else meta.provenance.orElse(provenance))
      .modify(_.calibreId)
      .setTo(if cleared(Source.Patch.Metadata.Field.CalibreId) then None else relinked.orElse(calibreId))

object Source:
  type Summary = Summary.T
  object Summary extends Newtype[String, Pure]
  type Text = Text.T
  object Text extends Newtype[String, Pure]
  type Venue = Venue.T
  object Venue extends Newtype[String, Pure]:
    extension (venue: Venue) def trimmed: Option[Venue] = Option(venue.value.trim).filter(_.nonEmpty).map(Venue(_))
  type Topics = Topics.T
  object Topics extends Newtype[String, Pure]
  type Regions = Regions.T
  object Regions extends Newtype[String, Pure]
  type Tags = Tags.T
  object Tags extends Newtype[String, Pure]:
    def stored[W](wire: W)(using RefinedType.Mirror[W]): Tags = Tags(s"$wire")
  type CitedByCount = CitedByCount.T
  object CitedByCount extends Newtype[Int, Pure]
  type InfluentialCitations = InfluentialCitations.T
  object InfluentialCitations extends Newtype[Int, Pure]
  type Provenance = Provenance.T
  object Provenance extends Newtype[String, Pure]
  type CalibreId = CalibreId.T
  object CalibreId extends Newtype[String, Pure]:
    extension (id: CalibreId)
      def trimmed: CalibreId = CalibreId(id.value.trim)
      def isEntryNumber: Boolean = id.value.matches("[0-9]+")
  type OcrMarkdown = OcrMarkdown.T
  object OcrMarkdown extends Newtype[String, Pure]
  type Notes = Notes.T
  object Notes extends Newtype[String, Pure]
  type UpdatedAt = UpdatedAt.T
  object UpdatedAt extends Newtype[String, Pure]

  type Bound = Bound.T
  object Bound extends Newtype[Long, Pure]:
    val Earliest: Bound = Bound(-1000000000L)
    val Latest: Bound = Bound(1000000000L)

    def stored[W](wire: W)(using RefinedType.Mirror[W]): Bound = Bound(s"$wire".toLong)

    extension (bound: Bound)
      def representable: Boolean = bound.value >= Earliest.value && bound.value <= Latest.value
      def year: Year = Year.stored(bound)

  enum Status derives CanEqual:
    case Foundational, Current, Contested, Superseded, Debunked, Retracted, Unassessed

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def wire: Status.Wire = Status.Wire(Ascii.lower((toString)))

  object Status:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def fromString(s: Wire): Status =
      values.find(_.toString.equalsIgnoreCase((s).value)).getOrElse(Unassessed)

    given WireEnumValues[Status]:
      def all: Array[Status] = values
      @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
      def wire(e: Status): WireEnumValues.Wire = WireEnumValues.Wire((Wire(e.toString.toLowerCase)).value)
      @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
      def fromWire(s: WireEnumValues.Wire): Option[Status] =
        values.find(_.toString.equalsIgnoreCase((s).value))

  type Uid = Uid.T

  object Uid extends Newtype[java.util.UUID, Pure]

  final case class Finding(
      id: Finding.Id,
      citekey: Citekey,
      claim: Finding.Claim,
      region: Option[Finding.Region],
      geo: Option[LatLon],
      period: Option[Period],
      periodName: Option[Finding.PeriodName],
      tags: List[Finding.Tags],
      confidence: Option[Confidence],
      significance: Option[Finding.Significance] = None
  ) derives CanEqual

  object Finding:
    type Ordinal = Ordinal.T
    object Ordinal extends Newtype[Int, Pure]:
      def at(index: Int): Ordinal = Ordinal(index)
    type Id = Id.T
    object Id extends Newtype[String, Pure]:
      def stored[W](wire: W)(using RefinedType.Mirror[W]): Id = Id(s"$wire")
      def of(citekey: Citekey, n: Ordinal): Id = Id(s"$citekey#$n")
    type Claim = Claim.T
    object Claim extends Newtype[String, Pure]:
      extension (claim: Claim) def field: Problem.Field = Problem.Field.of(Claim(s"finding '${claim.value.take(40)}'"))
    type Region = Region.T
    object Region extends Newtype[String, Pure]
    type PeriodName = PeriodName.T
    object PeriodName extends Newtype[String, Pure]
    type Tags = Tags.T
    object Tags extends Newtype[String, Pure]
    type Significance = Significance.T
    object Significance extends Newtype[String, Pure]

    final case class Input(
        claim: Claim,
        region: Option[Region] = None,
        lon: Option[Longitude] = None,
        lat: Option[Latitude] = None,
        periodStart: Option[Bound] = None,
        periodEnd: Option[Bound] = None,
        periodName: Option[PeriodName] = None,
        tags: List[Tags] = Nil,
        confidence: Option[Confidence.Wire] = None,
        significance: Option[Significance] = None
    )

    object Input:
      def of(f: Finding): Input = Input(
        claim = f.claim,
        region = f.region,
        lon = f.geo.map(_.lon),
        lat = f.geo.map(_.lat),
        periodStart = f.period.map(p => Bound.stored(p.start)),
        periodEnd = f.period.map(p => Bound.stored(p.end)),
        periodName = f.periodName,
        tags = f.tags,
        confidence = f.confidence.map(_.wire),
        significance = f.significance
      )

  final case class Put(
      title: Title,
      authors: List[AuthorName] = Nil,
      doi: Option[Doi] = None,
      year: Option[Year] = None,
      venue: Option[Venue] = None,
      status: Option[Status] = None,
      topics: List[Topics] = Nil,
      regions: List[Regions] = Nil,
      tags: List[Tags] = Nil,
      periodStart: Option[Bound] = None,
      periodEnd: Option[Bound] = None,
      summary: Option[Summary] = None,
      body: Option[OcrMarkdown] = None,
      notes: Option[Notes] = None,
      citedByCount: Option[CitedByCount] = None,
      influentialCitations: Option[InfluentialCitations] = None,
      provenance: Option[Provenance] = None,
      calibreId: Option[CalibreId] = None,
      findings: List[Finding.Input] = Nil,
      edges: List[Edge.Input] = Nil
  )

  object Put:
    def of(s: Source): Put = Put(
      title = s.title,
      authors = s.authors,
      doi = s.doi,
      year = s.year,
      venue = s.venue,
      status = Some(s.status),
      topics = s.topics,
      regions = s.regions,
      tags = s.tags,
      periodStart = s.period.map(p => Bound.stored(p.start)),
      periodEnd = s.period.map(p => Bound.stored(p.end)),
      summary = s.summary,
      body = s.ocrMarkdown,
      notes = s.notes,
      citedByCount = s.citedByCount,
      influentialCitations = s.influentialCitations,
      provenance = s.provenance,
      calibreId = s.calibreId,
      findings = s.findings.map(Finding.Input.of),
      edges = s.edges.map(e => Edge.Input(e.dst, e.kind))
    )

  final case class Patch(
      metadata: Option[Patch.Metadata] = None,
      summary: Option[Summary] = None,
      body: Option[OcrMarkdown] = None,
      notes: Option[Notes] = None,
      topics: Option[List[Topics]] = None,
      regions: Option[List[Regions]] = None,
      period: Option[Patch.Span] = None,
      tags: Option[ListEdit[Tags]] = None,
      findings: Option[Patch.Findings] = None,
      edges: Option[Patch.Edges] = None,
      ifUpdatedAt: Option[UpdatedAt] = None
  ) derives CanEqual:

    def followed(requested: Citekey, canonical: Citekey): Patch =
      if requested == canonical then this
      else
        val old = Edge.Target.of(requested)
        def fix(e: Edge.Input) = if e.src.flatMap(_.stated).contains(old) then e.modify(_.src).setTo(None) else e
        this.modify(_.edges).setTo(edges.map(ep => Patch.Edges(ep.add.map(fix), ep.remove.map(fix))))

  object Patch:
    final case class Span(start: Bound, end: Bound)

    final case class Findings(
        add: List[Finding.Input] = Nil,
        remove: List[Finding.Id] = Nil,
        replace: Option[List[Finding.Input]] = None
    )

    final case class Edges(add: List[Edge.Input] = Nil, remove: List[Edge.Input] = Nil)

    final case class Metadata(
        title: Option[Title] = None,
        authors: Option[List[AuthorName]] = None,
        year: Option[Year] = None,
        venue: Option[Venue] = None,
        doi: Option[Doi] = None,
        status: Option[Status] = None,
        provenance: Option[Provenance] = None,
        calibreId: Option[CalibreId] = None,
        clear: List[Metadata.Field] = Nil
    )

    object Metadata:
      enum Field derives CanEqual:
        case Year, Venue, Doi, Provenance, CalibreId

      object Field:
        type Wire = Wire.T
        object Wire extends Newtype[String, Pure]:
          def joined(wires: List[Wire]): Wire = Wire(wires.map(_.value).mkString(", "))

        def wireOf(f: Field): Wire = f match
          case Year       => Wire("year")
          case Venue      => Wire("venue")
          case Doi        => Wire("doi")
          case Provenance => Wire("provenance")
          case CalibreId  => Wire("calibreId")

  final case class Refusal(problem: Problem, part: Option[Refusal.Part] = None)

  object Refusal:
    enum Part derives CanEqual:
      case Period, Status

  def applyPut(citekey: Citekey, p: Put, aliases: Set[Citekey] = Set.empty): Either[Problem, Source] =
    val own = aliases.map(Edge.Target.of) + Edge.Target.of(citekey)
    for
      period <- periodOf(p.periodStart, p.periodEnd, Problem.Field("source"))
      fs <- numbered(citekey, p.findings)
      edges <- traverse(p.edges)(edgeOf(citekey, aliases, Problem.Field("edges"), _))
      _ <- edges
        .find(e => own.contains(e.dst))
        .fold[Either[Problem, Unit]](Right(()))(_ =>
          Left(
            Problem.Invalid.Inconsistent(
              NonEmptyVector.of(Problem.Field("src"), Problem.Field("dst")),
              Problem.Invalid.Exclusion.Distinct,
              Vector(Problem.Field("edges"))
            )
          )
        )
    yield Source(
      citekey = citekey,
      title = p.title,
      authors = p.authors,
      doi = p.doi.flatMap(_.trimmed),
      year = p.year,
      venue = p.venue.flatMap(_.trimmed),
      status = p.status.getOrElse(Status.Unassessed),
      topics = p.topics,
      regions = p.regions,
      tags = p.tags,
      period = period,
      summary = p.summary,
      citedByCount = p.citedByCount,
      influentialCitations = p.influentialCitations,
      provenance = p.provenance,
      calibreId = p.calibreId,
      ocrMarkdown = p.body,
      findings = fs,
      edges = edges.distinct,
      notes = p.notes,
      updatedAt = None
    )

  private def refused[A](r: Either[Problem, A]): Either[Refusal, A] = r.left.map(Refusal(_))

  private def edgesPatched(citekey: Citekey, current: List[Edge], p: Patch.Edges): Either[Problem, List[Edge]] =
    val self = Edge.Target.of(citekey)
    for
      removed <- traverse(p.remove)(edgeOf(citekey, Set.empty, Problem.Field("edges.remove"), _))
      added <- traverse(p.add)(edgeOf(citekey, Set.empty, Problem.Field("edges.add"), _))
      _ <- added
        .find(_.dst == self)
        .fold[Either[Problem, Unit]](Right(()))(_ =>
          Left(
            Problem.Invalid.Inconsistent(
              NonEmptyVector.of(Problem.Field("src"), Problem.Field("dst")),
              Problem.Invalid.Exclusion.Distinct,
              Vector(Problem.Field("edges"), Problem.Field("add"))
            )
          )
        )
    yield
      val gone = removed.toSet
      (current.map(_.modify(_.src).setTo(citekey)).filterNot(gone) ++ added.filterNot(gone)).distinct

  private def edgeOf(
      citekey: Citekey,
      aliases: Set[Citekey],
      part: Problem.Field,
      in: Edge.Input
  ): Either[Problem, Edge] =
    val own = aliases.map(Edge.Target.of) + Edge.Target.of(citekey)
    in.src.flatMap(_.stated) match
      case Some(other) if !own.contains(other) =>
        Left(
          Problem.Invalid.StoredOn(
            Problem.TypeName.named[Edge],
            Problem.Raw.of(Edge.Target.arrow(other, in.kind, in.dst)),
            Problem.Raw.of(other),
            Vector(part)
          )
        )
      case _ => Right(Edge(citekey, in.dst.tidy, in.kind))

  private def metadataChecked(m: Patch.Metadata): Either[Problem, Option[CalibreId]] =
    val both = m.clear.filter {
      case Patch.Metadata.Field.Year       => m.year.isDefined
      case Patch.Metadata.Field.Venue      => m.venue.isDefined
      case Patch.Metadata.Field.Doi        => m.doi.isDefined
      case Patch.Metadata.Field.Provenance => m.provenance.isDefined
      case Patch.Metadata.Field.CalibreId  => m.calibreId.isDefined
    }
    if both.nonEmpty then
      Left(
        Problem.Invalid.Repeated(
          Problem.TypeName.named[Patch.Metadata.Field],
          Problem.Raw.of(Patch.Metadata.Field.Wire.joined(both.map(Patch.Metadata.Field.wireOf))),
          Vector(Problem.Field("metadata"))
        )
      )
    else
      m.calibreId.map(_.trimmed) match
        case Some(id) if !id.isEntryNumber =>
          Left(
            Problem.Invalid.Unreadable(
              Problem.TypeName.of(CalibreId),
              Problem.Raw.of(id),
              Vector(Problem.Raw("1805")),
              Vector(Problem.Field("metadata"), Problem.Field("calibreId"))
            )
          )
        case relinked => Right(relinked)

  private def findingsPatched(
      citekey: Citekey,
      current: List[Finding],
      p: Patch.Findings
  ): Either[Problem, List[Finding]] =
    for
      base <- p.replace.fold[Either[Problem, List[Finding]]](Right(current))(numbered(citekey, _))
      kept = base.filterNot(f => p.remove.contains(f.id))
      added <- allocate(citekey, kept, p.add)
    yield kept ++ added

  private def numbered(citekey: Citekey, inputs: List[Finding.Input]): Either[Problem, List[Finding]] =
    traverse(inputs.zipWithIndex)((in, i) => toFinding(citekey, Finding.Id.of(citekey, Finding.Ordinal.at(i)), in))

  private def allocate(
      citekey: Citekey,
      existing: List[Finding],
      adds: List[Finding.Input]
  ): Either[Problem, List[Finding]] =
    @tailrec def loop(
        rest: List[Finding.Input],
        used: Set[Finding.Id],
        acc: List[Either[Problem, Finding]]
    ): List[Either[Problem, Finding]] =
      rest match
        case Nil        => acc.reverse
        case in :: tail =>
          val id =
            Iterator.from(0).map(n => Finding.Id.of(citekey, Finding.Ordinal.at(n))).find(n => !used.contains(n)).get
          loop(tail, used + id, toFinding(citekey, id, in) :: acc)
    traverse(loop(adds, existing.map(_.id).toSet, Nil))(identity)

  private def toFinding(citekey: Citekey, id: Finding.Id, in: Finding.Input): Either[Problem, Finding] =
    val what = in.claim.field
    for
      p <- periodOf(in.periodStart, in.periodEnd, what)
      conf <- confidenceOf(in.confidence, what)
    yield
      val geo = (in.lon, in.lat) match
        case (Some(x), Some(y)) => Some(LatLon(y, x))
        case _                  => None
      Finding(id, citekey, in.claim, in.region, geo, p, in.periodName, in.tags, conf, in.significance)

  private def confidenceOf(raw: Option[Confidence.Wire], what: Problem.Field): Either[Problem, Option[Confidence]] =
    raw.flatMap(_.stated) match
      case None    => Right(None)
      case Some(c) =>
        Confidence
          .fromString(c)
          .map(Some(_))
          .toRight(
            Problem.Invalid.Unknown(
              Problem.TypeName.named[Confidence],
              Problem.Raw.of(c),
              Confidence.values.toVector.map(v => Problem.Raw.of(v.wire)),
              Vector(what)
            )
          )

  private def periodOf(start: Option[Bound], end: Option[Bound], what: Problem.Field): Either[Problem, Option[Period]] =
    def unordered = Problem.Invalid.Inconsistent(
      NonEmptyVector.of(Problem.Field("period_start"), Problem.Field("period_end")),
      Problem.Invalid.Exclusion.Ordered,
      Vector(what)
    )
    (start, end) match
      case (Some(a), _) if !a.representable => Left(outOfRange(what, Problem.Field("period_start"), a))
      case (_, Some(b)) if !b.representable => Left(outOfRange(what, Problem.Field("period_end"), b))
      case (Some(a), Some(b))               => Period.from(a.year, b.year).map(Some(_)).left.map(_ => unordered)
      case (None, None)                     => Right(None)
      case _                                =>
        Left(
          Problem.Invalid.Inconsistent(
            NonEmptyVector.of(Problem.Field("period_start"), Problem.Field("period_end")),
            Problem.Invalid.Exclusion.Together,
            Vector(what)
          )
        )

  private def outOfRange(what: Problem.Field, field: Problem.Field, v: Bound): Problem =
    Problem.Invalid.OutOfTime(
      Problem.Invalid.Year.of(v),
      Problem.Invalid.Year.of(Bound.Earliest),
      Problem.Invalid.Year.of(Bound.Latest),
      Vector(what, field)
    )

  private def superseding(status: Status, edges: List[Edge]): Either[Problem, Unit] =
    if status == Status.Superseded && !edges.exists(_.kind == Edge.Kind.SupersededBy)
    then
      Left(
        Problem.Invalid.Missing(Problem.Field("superseded_by"), Vector(Problem.Field("edges"), Problem.Field("add")))
      )
    else Right(())

  private def traverse[A, B](as: List[A])(f: A => Either[Problem, B]): Either[Problem, List[B]] =
    as.foldLeft[Either[Problem, List[B]]](Right(Nil))((acc, a) => acc.flatMap(bs => f(a).map(bs :+ _)))
