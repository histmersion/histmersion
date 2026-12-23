package com.histmersion
package domain.library.stored

import domain.automation.agents.{Checkpoint, RunSteps}
import domain.catalogue.places.Place
import domain.kernel.geo.{Latitude, LatLon, Longitude}
import domain.kernel.time.{Period, Year}
import domain.library.Citekey
import domain.library.acquisition.Work
import domain.library.findings.Finding
import domain.library.findings.stored.FindingRow
import domain.library.sources.{Body, Source}
import domain.library.sources.stored.SourceRow
import domain.library.workflows.{Enrichment, EnrichmentCheck, EnrichSource}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.jobs.RunJobs

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException, JsonValueCodec}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

private[library] object EnrichmentCheckpoints:
  def codecs: EnrichSource.Codecs = Codecs()

  final private class Codecs extends EnrichSource.Codecs:
    def classification: RunSteps.Codec[EnrichmentCheck.Classification] =
      codec[Classification, EnrichmentCheck.Classification](
        row => Right(row.transformInto[EnrichmentCheck.Classification]),
        _.transformInto[Classification]
      )
    def findings: RunSteps.Codec[EnrichmentCheck.Findings] = codec[Findings, EnrichmentCheck.Findings](
      row => Right(row.transformInto[EnrichmentCheck.Findings]),
      _.transformInto[Findings]
    )
    def notesAnswer: RunSteps.Codec[Source.Notes] = codec[Notes, Source.Notes](row => Right(row.notes), Notes(_))

    def loaded: RunSteps.Codec[EnrichSource.Loaded] = codec[Loaded, EnrichSource.Loaded](
      row =>
        for
          status <- SourceRow.status(row.status).toRight(unreadable)
          span <- optional(row.period)(_.model)
        yield row
          .into[EnrichSource.Loaded]
          .withFieldConst(_.status, status)
          .withFieldConst(_.period, span)
          .withFieldComputed(_.hasSummary, value => filled(value.hasSummary))
          .withFieldComputed(_.hasNotes, value => filled(value.hasNotes))
          .withFieldComputed(_.hasPeriod, value => filled(value.hasPeriod))
          .transform,
      value =>
        value
          .into[Loaded]
          .withFieldComputed(_.status, value => SourceRow.word(value.status))
          .withFieldComputed(_.period, _.period.map(Span.of))
          .withFieldComputed(_.hasSummary, _.hasSummary == EnrichSource.Filled.Yes)
          .withFieldComputed(_.hasNotes, _.hasNotes == EnrichSource.Filled.Yes)
          .withFieldComputed(_.hasPeriod, _.hasPeriod == EnrichSource.Filled.Yes)
          .transform
    )

    def metadata: RunSteps.Codec[EnrichSource.Metadata] = codec[Metadata, EnrichSource.Metadata](
      row =>
        Right(
          row
            .into[EnrichSource.Metadata]
            .withFieldComputed(_.checked, value => ran(value.checked))
            .withFieldComputed(_.note, value => Option.when(value.note != EnrichmentCheck.Text(""))(value.note))
            .transform
        ),
      value =>
        value
          .into[Metadata]
          .withFieldComputed(_.checked, _.checked == EnrichSource.Ran.Yes)
          .withFieldComputed(_.note, _.note.getOrElse(EnrichmentCheck.Text("")))
          .transform
    )

    def classified: RunSteps.Codec[EnrichmentCheck.Checked[EnrichmentCheck.Classified]] =
      checked[Classified, EnrichmentCheck.Classified](
        row =>
          for
            status <- SourceRow.status(row.status).toRight(unreadable)
            span <- optional(row.period)(_.model)
          yield row
            .into[EnrichmentCheck.Classified]
            .withFieldConst(_.status, status)
            .withFieldConst(_.period, span)
            .transform,
        value =>
          value
            .into[Classified]
            .withFieldComputed(_.status, value => SourceRow.word(value.status))
            .withFieldComputed(_.period, _.period.map(Span.of))
            .transform
      )

    def verified: RunSteps.Codec[EnrichmentCheck.Checked[EnrichmentCheck.VerifiedFindings]] =
      checked[VerifiedFindings, EnrichmentCheck.VerifiedFindings](
        row =>
          sequence(row.findings)(_.model).map(findings =>
            EnrichmentCheck.VerifiedFindings(findings, proposed = row.proposed, quoteFailed = row.quoteFailed)
          ),
        value =>
          VerifiedFindings(
            value.findings.map(Verified.of),
            proposed = value.proposed,
            quoteFailed = value.quoteFailed
          )
      )

    def geocoded: RunSteps.Codec[EnrichSource.Geocoded] = codec[Geocoded, EnrichSource.Geocoded](
      row =>
        sequence(row.findings)(_.model).map(findings =>
          EnrichSource.Geocoded(
            findings,
            row.choices.transformInto[Vector[EnrichSource.Choice]]
          )
        ),
      value => Geocoded(value.findings.map(Input.of), value.choices.transformInto[Vector[Choice]])
    )
    def notes: RunSteps.Codec[Source.Notes] = codec[Source.Notes, Source.Notes](Right(_), identity)
    def patched: RunSteps.Codec[EnrichSource.Patched] = codec[Patched, EnrichSource.Patched](
      row => Right(row.transformInto[EnrichSource.Patched]),
      _.transformInto[Patched]
    )
    def upstreamed: RunSteps.Codec[EnrichSource.Upstreamed] = codec[Upstreamed, EnrichSource.Upstreamed](
      row =>
        Right(
          row
            .into[EnrichSource.Upstreamed]
            .withFieldComputed(_.ran, value => ran(value.ran))
            .withFieldComputed(
              _.retracted,
              value => if value.retracted then EnrichSource.Retracted.Yes else EnrichSource.Retracted.No
            )
            .transform
        ),
      value =>
        value
          .into[Upstreamed]
          .withFieldComputed(_.ran, _.ran == EnrichSource.Ran.Yes)
          .withFieldComputed(_.retracted, _.retracted == EnrichSource.Retracted.Yes)
          .transform
    )
    def status: RunSteps.Codec[EnrichSource.Routed] = codec[Routed, EnrichSource.Routed](
      row => Right(row.transformInto[EnrichSource.Routed]),
      _.transformInto[Routed]
    )
    def closed: RunSteps.Codec[EnrichSource.Closed] = codec[Closed, EnrichSource.Closed](
      row => Right(row.transformInto[EnrichSource.Closed]),
      _.transformInto[Closed]
    )

  final private case class StatedYear(value: EnrichmentCheck.StatedYear.Number, unit: EnrichmentCheck.Text)
      derives KindlingsJsonValueCodec
  final private case class StatedPeriod(start: StatedYear, end: StatedYear, name: Option[Finding.PeriodName])
      derives KindlingsJsonValueCodec
  final private case class Classification(
      summary: Source.Summary,
      topics: Vector[Source.Topic],
      regions: Vector[Source.Region],
      tags: Vector[Source.Tag],
      period: Option[StatedPeriod],
      status: EnrichmentCheck.Text,
      statusEvidence: EnrichmentCheck.Text
  ) derives KindlingsJsonValueCodec
  final private case class Proposal(
      claim: Finding.Claim,
      quote: Enrichment.Quote,
      place: Option[Finding.Region],
      placeKind: Option[EnrichmentCheck.Text],
      start: Option[StatedYear],
      end: Option[StatedYear],
      periodName: Option[Finding.PeriodName],
      tags: Vector[Finding.Tag],
      confidence: EnrichmentCheck.Text
  ) derives KindlingsJsonValueCodec
  final private case class Findings(findings: Vector[Proposal]) derives KindlingsJsonValueCodec
  final private case class Notes(notes: Source.Notes) derives KindlingsJsonValueCodec

  final private case class Span(start: Year, end: Year) derives KindlingsJsonValueCodec:
    def model: Either[RunSteps.Feedback, Period] = Period.from(start = start, end = end).left.map(_ => unreadable)
  private object Span:
    def of(period: Period): Span = period.transformInto[Span]

  final private case class Window(
      index: Enrichment.Window.Index,
      heading: Option[Enrichment.Window.Heading],
      text: Body.Text
  ) derives KindlingsJsonValueCodec
  final private case class Loaded(
      citekey: Citekey,
      title: Source.Title,
      authors: Vector[Source.Author],
      year: Option[Year],
      venue: Option[Source.Venue],
      status: String,
      hasSummary: Boolean,
      hasNotes: Boolean,
      hasPeriod: Boolean,
      period: Option[Span],
      topics: Vector[Source.Topic],
      regions: Vector[Source.Region],
      existingClaims: Vector[Finding.Claim],
      updatedAt: Source.Time,
      head: Body.Text,
      windows: Vector[Window],
      tags: Vector[Source.Tag],
      doi: Option[Work.Doi]
  ) derives KindlingsJsonValueCodec
  final private case class Metadata(
      checked: Boolean,
      differences: Vector[EnrichmentCheck.Text],
      note: EnrichmentCheck.Text
  ) derives KindlingsJsonValueCodec
  final private case class Classified(
      summary: Source.Summary,
      topics: Vector[Source.Topic],
      regions: Vector[Source.Region],
      tags: Vector[Source.Tag],
      period: Option[Span],
      periodName: Option[Finding.PeriodName],
      status: String,
      statusEvidence: EnrichmentCheck.Text
  ) derives KindlingsJsonValueCodec

  final private case class Verified(
      claim: Finding.Claim,
      quote: Enrichment.Quote,
      ratio: Enrichment.Ratio,
      place: Option[Finding.Region],
      start: Option[Year],
      end: Option[Year],
      periodName: Option[Finding.PeriodName],
      tags: Vector[Finding.Tag],
      confidence: String,
      placeKind: Option[EnrichmentCheck.Text]
  ) derives KindlingsJsonValueCodec:
    def model: Either[RunSteps.Feedback, EnrichmentCheck.Verified] =
      for
        confidence <- FindingRow.confidence(confidence).toRight(unreadable)
        period <- span(start = start, end = end)
      yield this
        .into[EnrichmentCheck.Verified]
        .withFieldConst(_.confidence, confidence)
        .withFieldConst(_.period, period)
        .transform
  private object Verified:
    def of(value: EnrichmentCheck.Verified): Verified = value
      .into[Verified]
      .withFieldComputed(_.confidence, value => FindingRow.word(value.confidence))
      .withFieldComputed(_.start, _.period.map(_.start))
      .withFieldComputed(_.end, _.period.map(_.end))
      .transform
  final private case class VerifiedFindings(
      findings: Vector[Verified],
      proposed: EnrichmentCheck.Count,
      quoteFailed: EnrichmentCheck.Count
  ) derives KindlingsJsonValueCodec

  final private case class Input(
      claim: Finding.Claim,
      region: Option[Finding.Region],
      lat: Option[Latitude],
      lon: Option[Longitude],
      periodStart: Option[Year],
      periodEnd: Option[Year],
      periodName: Option[Finding.PeriodName],
      tags: Vector[Finding.Tag],
      confidence: Option[String],
      significance: Option[String]
  ) derives KindlingsJsonValueCodec:
    def model: Either[RunSteps.Feedback, Finding.Input] =
      for
        confidence <- optional(confidence)(FindingRow.confidence(_).toRight(unreadable))
        significance <- optional(significance)(FindingRow.significance(_).toRight(unreadable))
        period <- span(start = periodStart, end = periodEnd)
        point <- (lat, lon) match
          case (Some(latitude), Some(longitude)) => Right(Some(LatLon(latitude, longitude)))
          case (None, None)                      => Right(None)
          case _                                 => Left(unreadable)
      yield this
        .into[Finding.Input]
        .withFieldConst(_.confidence, confidence)
        .withFieldConst(_.significance, significance)
        .withFieldConst(_.period, period)
        .withFieldConst(_.point, point)
        .transform
  private object Input:
    def of(value: Finding.Input): Input = value
      .into[Input]
      .withFieldComputed(_.confidence, _.confidence.map(FindingRow.word))
      .withFieldComputed(_.significance, _.significance.map(FindingRow.word))
      .withFieldComputed(_.lat, _.point.map(_.latitude))
      .withFieldComputed(_.lon, _.point.map(_.longitude))
      .withFieldComputed(_.periodStart, _.period.map(_.start))
      .withFieldComputed(_.periodEnd, _.period.map(_.end))
      .transform
  final private case class Choice(
      claim: Finding.Claim,
      asked: Finding.Region,
      placeId: Option[Place.Id],
      label: Option[Place.Label],
      approximate: Option[EnrichmentCheck.Text]
  ) derives KindlingsJsonValueCodec
  final private case class Geocoded(findings: Vector[Input], choices: Vector[Choice]) derives KindlingsJsonValueCodec
  final private case class Patched(
      findingsAdded: EnrichmentCheck.Count,
      fieldsSet: Vector[EnrichmentCheck.Text],
      statusProposal: Option[EnrichmentCheck.Text]
  ) derives KindlingsJsonValueCodec
  final private case class Upstreamed(ran: Boolean, summary: EnrichmentCheck.Text, retracted: Boolean)
      derives KindlingsJsonValueCodec
  final private case class Routed(
      applied: Option[EnrichmentCheck.Text],
      approval: Option[EnrichmentCheck.Text],
      note: EnrichmentCheck.Text
  ) derives KindlingsJsonValueCodec
  final private case class Closed(
      line: RunJobs.Progress,
      lint: Vector[EnrichmentCheck.Text],
      acquire: Option[EnrichmentCheck.Text]
  ) derives KindlingsJsonValueCodec

  private def filled(value: Boolean): EnrichSource.Filled =
    if value then EnrichSource.Filled.Yes else EnrichSource.Filled.No
  private def ran(value: Boolean): EnrichSource.Ran = if value then EnrichSource.Ran.Yes else EnrichSource.Ran.No
  private def unreadable: RunSteps.Feedback = RunSteps.Feedback("the checkpoint is not the step's stored shape")
  private def optional[A, B](value: Option[A])(
      read: A -> Either[RunSteps.Feedback, B]
  ): Either[RunSteps.Feedback, Option[B]] =
    value.fold[Either[RunSteps.Feedback, Option[B]]](Right(None))(value => read(value).map(Some(_)))
  private def sequence[A, B](
      values: Vector[A]
  )(read: A -> Either[RunSteps.Feedback, B]): Either[RunSteps.Feedback, Vector[B]] =
    values.foldLeft[Either[RunSteps.Feedback, Vector[B]]](Right(Vector.empty))((before, value) =>
      before.flatMap(done => read(value).map(done :+ _))
    )
  private def span(start: Option[Year], end: Option[Year]): Either[RunSteps.Feedback, Option[Period]] =
    start
      .orElse(end)
      .fold[Either[RunSteps.Feedback, Option[Period]]](Right(None))(first =>
        Period.from(start = first, end = end.getOrElse(first)).left.map(_ => unreadable).map(Some(_))
      )

  private def checked[S, A](decoded: S -> Either[RunSteps.Feedback, A], encoded: A -> S)(using
      JsonValueCodec[S]
  ): RunSteps.Codec[EnrichmentCheck.Checked[A]] =
    val retained = codec[S, EnrichmentCheck.Checked[A]](
      row => decoded(row).map(EnrichmentCheck.Checked(_, Vector.empty)),
      value => encoded(value.value)
    )
    new RunSteps.Codec[EnrichmentCheck.Checked[A]]:
      def read(output: Checkpoint.Output): Either[RunSteps.Feedback, EnrichmentCheck.Checked[A]] = retained.read(output)
      def write(value: EnrichmentCheck.Checked[A]): Checkpoint.Output = retained.write(value)
      override def warnings(value: EnrichmentCheck.Checked[A]): Vector[RunJobs.Warning] =
        value.warnings.map(RunJobs.Warning.lift.carried(_))

  private def codec[S, A](decoded: S -> Either[RunSteps.Feedback, A], encoded: A -> S)(using
      JsonValueCodec[S]
  ): RunSteps.Codec[A] =
    new RunSteps.Codec[A]:
      def read(output: Checkpoint.Output): Either[RunSteps.Feedback, A] =
        try
          readFromString[Option[S]](Text.raw(output))(using summon[KindlingsJsonValueCodec[Option[S]]])
            .toRight(unreadable)
            .flatMap(decoded)
        catch case _: JsonReaderException => Left(unreadable)
      def write(value: A): Checkpoint.Output = Text.output(writeToString(encoded(value)))

  private object Text extends Newtype[String, Pure]:
    def raw(output: Checkpoint.Output): String = unwrap(lift.carried(output))
    def output(document: String): Checkpoint.Output = Checkpoint.Output.lift.carried(carry(document))
