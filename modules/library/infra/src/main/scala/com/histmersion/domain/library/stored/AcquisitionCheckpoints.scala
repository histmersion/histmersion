package com.histmersion
package domain.library.stored

import domain.automation.agents.{Checkpoint, RunSteps}
import domain.automation.subjects.Goal
import domain.kernel.entity.Id
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.acquisition.{Candidate, Work}
import domain.library.workflows.AcquisitionSweep
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.jobs.{Job, RunJobs}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException, JsonValueCodec}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

private[library] object AcquisitionCheckpoints:
  def codecs: AcquisitionSweep.Codecs = Codecs()

  final private class Codecs extends AcquisitionSweep.Codecs:
    private[library] def ingesting: RunSteps.Codec[AcquisitionSweep.Ingesting] =
      codec[Ingesting, AcquisitionSweep.Ingesting](
        row => Option(row.tried).toRight(unreadable).flatMap(_.decoded).map(AcquisitionSweep.Ingesting(_, row.job)),
        value => Ingesting(Tried.of(value.tried), value.job)
      )
    def ranking: RunSteps.Codec[AcquisitionSweep.Ranking] = codec[Ranking, AcquisitionSweep.Ranking](
      row => Right(row.transformInto[AcquisitionSweep.Ranking]),
      _.transformInto[Ranking]
    )
    def discovered: RunSteps.Codec[AcquisitionSweep.Discovery] = codec[Found, AcquisitionSweep.Discovery](
      row =>
        for
          candidates <- sequence(row.candidates)(_.decoded)
          skipped <- sequence(row.skipped.toVector)((label, count) =>
            Label.reason(label).toRight(unreadable).map(AcquisitionSweep.Skipped(_, count))
          )
        yield AcquisitionSweep.Discovery(
          AcquisitionSweep.Loaded(row.title, row.notes, row.queries),
          candidates,
          skipped.sortBy(_.reason.ordinal),
          row.stored.toVector.sortBy(_._2).map((doi, id) => AcquisitionSweep.Stored(doi, id))
        ),
      value =>
        Found(
          value.loaded.title,
          value.loaded.notes,
          value.loaded.queries,
          value.offered.map(Offered.of),
          value.skipped.map(row => Label.of(row.reason) -> row.count).toMap,
          value.stored.map(row => row.doi -> row.id).toMap
        )
    )
    def ranked: RunSteps.Codec[AcquisitionSweep.Checked] =
      val retained = codec[Vector[Picked], AcquisitionSweep.Checked](
        rows => sequence(rows)(_.decoded).map(AcquisitionSweep.Checked(_, Vector.empty)),
        _.picks.map(Picked.of)
      )(using summon[KindlingsJsonValueCodec[Vector[Picked]]])
      new RunSteps.Codec[AcquisitionSweep.Checked]:
        def read(output: Checkpoint.Output): Either[RunSteps.Feedback, AcquisitionSweep.Checked] = retained.read(output)
        def write(value: AcquisitionSweep.Checked): Checkpoint.Output = retained.write(value)
        override def warnings(value: AcquisitionSweep.Checked): Vector[RunJobs.Warning] =
          value.warnings.map(RunJobs.Warning.lift.carried(_))
    def ingested: RunSteps.Codec[Vector[AcquisitionSweep.Ingested]] =
      codec[Vector[Ingested], Vector[AcquisitionSweep.Ingested]](
        rows => sequence(rows)(_.decoded),
        _.map(Ingested.of)
      )(using summon[KindlingsJsonValueCodec[Vector[Ingested]]])
    def tried: RunSteps.Codec[AcquisitionSweep.Tried] = codec[Tried, AcquisitionSweep.Tried](
      _.decoded,
      Tried.of
    )
    def count: RunSteps.Codec[AcquisitionSweep.Count] =
      codec[AcquisitionSweep.Count, AcquisitionSweep.Count](Right(_), identity)
    def parked: RunSteps.Codec[AcquisitionSweep.Parked] = codec[Parked, AcquisitionSweep.Parked](
      row => Right(row.transformInto[AcquisitionSweep.Parked]),
      _.transformInto[Parked]
    )
    def closed: RunSteps.Codec[RunJobs.Progress] = codec[RunJobs.Progress, RunJobs.Progress](Right(_), identity)

  final private case class Pick(doi: AcquisitionSweep.Text, why: AcquisitionSweep.Text) derives KindlingsJsonValueCodec
  final private case class Ranking(picks: Vector[Pick]) derives KindlingsJsonValueCodec
  final private case class Found(
      title: Goal.Title,
      notes: Option[AcquisitionSweep.Text],
      queries: Vector[AcquisitionSweep.Text],
      candidates: Vector[Offered],
      skipped: Map[Label, AcquisitionSweep.Count],
      stored: Map[Work.Doi, Candidate.Id]
  ) derives KindlingsJsonValueCodec

  final private case class Offered(
      doi: Work.Doi,
      title: Work.Title,
      year: Option[Year],
      authors: Vector[Work.Author],
      venue: Option[Work.Venue],
      isOa: Boolean,
      query: AcquisitionSweep.Text,
      abstractText: Option[AcquisitionSweep.Text]
  ) derives KindlingsJsonValueCodec:
    def decoded: Either[RunSteps.Feedback, AcquisitionSweep.Offered] = Right(
      this
        .into[AcquisitionSweep.Offered]
        .withFieldComputed(_.access, row => if row.isOa then Candidate.OpenAccess.Open else Candidate.OpenAccess.Closed)
        .withFieldRenamed(_.abstractText, _.summary)
        .transform
    )
  private object Offered:
    def of(value: AcquisitionSweep.Offered): Offered = value
      .into[Offered]
      .withFieldComputed(_.isOa, _.access == Candidate.OpenAccess.Open)
      .withFieldRenamed(_.summary, _.abstractText)
      .transform

  final private case class Picked(candidate: Offered, why: AcquisitionSweep.Text) derives KindlingsJsonValueCodec:
    def decoded: Either[RunSteps.Feedback, AcquisitionSweep.Picked] =
      Option(candidate).toRight(unreadable).flatMap(_.decoded).map(AcquisitionSweep.Picked(_, why))
  private object Picked:
    def of(value: AcquisitionSweep.Picked): Picked = Picked(Offered.of(value.candidate), value.why)

  final private case class Ingested(doi: Work.Doi, citekey: Text) derives KindlingsJsonValueCodec:
    def decoded: Either[RunSteps.Feedback, AcquisitionSweep.Ingested] =
      Text.source(citekey).toRight(unreadable).map(AcquisitionSweep.Ingested(doi, _))
  private object Ingested:
    def of(value: AcquisitionSweep.Ingested): Ingested = Ingested(value.doi, Text.citekey(value.source))

  final private case class Failed(doi: Work.Doi, why: IssueRow, noCopy: Boolean) derives KindlingsJsonValueCodec:
    def decoded: Either[RunSteps.Feedback, AcquisitionSweep.Failed] = Option(why)
      .toRight(unreadable)
      .map(issue =>
        AcquisitionSweep
          .Failed(doi, issue.issue, if noCopy then AcquisitionSweep.Failure.NoCopy else AcquisitionSweep.Failure.Other)
      )
  private object Failed:
    def of(value: AcquisitionSweep.Failed): Failed =
      Failed(value.doi, IssueRow.of(value.why), noCopy = value.failure == AcquisitionSweep.Failure.NoCopy)
  final private case class Tried(ingested: Vector[Ingested], failed: Vector[Failed]) derives KindlingsJsonValueCodec:
    def decoded: Either[RunSteps.Feedback, AcquisitionSweep.Tried] = for
      kept <- sequence(ingested)(_.decoded)
      missed <- sequence(failed)(_.decoded)
    yield AcquisitionSweep.Tried(kept, missed)
  private object Tried:
    def of(value: AcquisitionSweep.Tried): Tried = Tried(value.ingested.map(Ingested.of), value.failed.map(Failed.of))
  final private case class Ingesting(tried: Tried, job: Option[Id[Job]]) derives KindlingsJsonValueCodec
  final private case class Parked(waiting: AcquisitionSweep.Count, known: AcquisitionSweep.Count)
      derives KindlingsJsonValueCodec

  private type Label = Label.T
  private object Label extends Newtype[String, Pure]:
    def of(reason: AcquisitionSweep.LeftOut): Label = carry(reason match
      case AcquisitionSweep.LeftOut.NoDoi         => "no DOI"
      case AcquisitionSweep.LeftOut.Retracted     => "retracted"
      case AcquisitionSweep.LeftOut.InCorpus      => "in the corpus"
      case AcquisitionSweep.LeftOut.AlreadyQueued => "already queued"
      case AcquisitionSweep.LeftOut.OverLimit     => "over the sweep limit"
      case AcquisitionSweep.LeftOut.Known         => "in the corpus or queued")
    def reason(label: Label): Option[AcquisitionSweep.LeftOut] = AcquisitionSweep.LeftOut.values.find(of(_) == label)

  private def sequence[A, B](
      values: Vector[A]
  )(read: A -> Either[RunSteps.Feedback, B]): Either[RunSteps.Feedback, Vector[B]] =
    values.foldLeft[Either[RunSteps.Feedback, Vector[B]]](Right(Vector.empty))((before, row) =>
      for kept <- before; present <- Option(row).toRight(unreadable); value <- read(present) yield kept :+ value
    )

  private def unreadable: RunSteps.Feedback = RunSteps.Feedback("the checkpoint is not the step's stored shape")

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

  private type Text = Text.T
  private object Text extends Newtype[String, Pure]:
    private def projected: Text = carry("(dry run: not written)")
    def citekey(source: AcquisitionSweep.Ingested.Source): Text = source match
      case AcquisitionSweep.Ingested.Source.Stored(key) => lift.carried(key)
      case AcquisitionSweep.Ingested.Source.Projected   => projected
    def source(text: Text): Option[AcquisitionSweep.Ingested.Source] =
      if text == projected then Some(AcquisitionSweep.Ingested.Source.Projected)
      else Citekey.lift.parsed(text).toOption.map(AcquisitionSweep.Ingested.Source.Stored(_))
    def raw(output: Checkpoint.Output): String = unwrap(lift.carried(output))
    def output(document: String): Checkpoint.Output = Checkpoint.Output.lift.carried(carry(document))
