package com.histmersion
package domain.library.workflows.acquire

import domain.automation.agents.{Checkpoint, RunOptions, RunService, RunSteps}
import domain.kernel.creator.Creator
import domain.kernel.problem.{Problem, Problems}
import domain.library.acquisition.{AcquisitionIssue, Candidate}
import domain.library.workflows.AcquisitionSweep
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.registry.Answers
import util.database.Savepoints
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

final class Ingester(
    owner: AcquisitionSweep.Owner,
    legal: AcquisitionSweep.Legal,
    transaction: Savepoints,
    codecs: AcquisitionSweep.Codecs,
    options: RunOptions.Reader,
    answers: Answers
) extends AcquisitionSweep.Ingester:
  def ingest(
      run: RunService.Record,
      loaded: AcquisitionSweep.Loaded,
      picks: Vector[AcquisitionSweep.Picked],
      allowance: AcquisitionSweep.Allowance,
      steps: RunSteps
  )(using Creator): Either[RunSteps.Halt, AcquisitionSweep.Tried] =
    val _ = loaded
    options.read(run.row.params).left.map(RunSteps.Halt.Fail(_)).flatMap { parameters =>
      if run.row.specification.manager.nonEmpty && parameters.oaBacklog.contains(RunOptions.Switch.On) then
        execute(run, picks, allowance, steps, codecs.tried, identity)
      else
        execute(run, picks, allowance, steps, codecs.ingested, _.ingested)
          .map(taken => AcquisitionSweep.Tried(taken, Vector.empty))
    }

  private def execute[A](
      run: RunService.Record,
      picks: Vector[AcquisitionSweep.Picked],
      allowance: AcquisitionSweep.Allowance,
      steps: RunSteps,
      accepted: RunSteps.Codec[A],
      completed: AcquisitionSweep.Tried -> A
  )(using Creator): Either[RunSteps.Halt, A] =
    val publication = owner
    val savepoints = transaction
    val adapter = legal
    val messages = answers
    val observations = steps.observations
    val history = codecs.ingesting
    val fold = new RunSteps.Fold[AcquisitionSweep.Ingesting, AcquisitionSweep.Picked, A]:
      def inputs: Vector[AcquisitionSweep.Picked] = picks.filter(_.candidate.access == Candidate.OpenAccess.Open)
      def initial: AcquisitionSweep.Ingesting = AcquisitionSweep.Ingesting(AcquisitionSweep.Tried.none, None)
      def state: RunSteps.Codec[AcquisitionSweep.Ingesting] = history
      def result: RunSteps.Codec[A] = accepted
      def decision(value: AcquisitionSweep.Ingesting): RunSteps.Fold.Decision =
        if allowance.remaining(value.tried.ingested) == AcquisitionSweep.Allowance.Capacity.Full then
          RunSteps.Fold.Decision.Done
        else RunSteps.Fold.Decision.More
      def finish(value: AcquisitionSweep.Ingesting): A = completed(value.tried)
    val after = (progress: AcquisitionSweep.Ingesting) =>
      progress.job.fold[Either[RunSteps.Halt, Unit]](Right(()))(job =>
        adapter.activate(run, job).left.map(RunSteps.Halt.Pause(_))
      )
    steps.folded(Checkpoint.Name("ingest"), fold, Some(after))(pick =>
      val read: Either[Problems, Option[AcquisitionSweep.Prepared]] =
        if run.row.dry == RunJobs.Dry.Yes then Right(None) else adapter.prepare(run, pick).map(Some(_))
      Right(read)
    ) { (before, pick, read, writes) =>
      val attempted: Either[Problems, Either[Problems, AcquisitionSweep.Published]] = read match
        case Left(problems)  => Right(Left(problems))
        case Right(prepared) =>
          savepoints.attempt(
            writes.write(Documents.work(pick)) {
              prepared
                .toRight(NonEmptyVector.one(AcquisitionSweep.Refused.NoLegalCopy(pick.candidate.doi)))
                .flatMap(publication.ingest(run, pick, _))
            }(
              AcquisitionSweep.Published(
                AcquisitionSweep.Ingested(pick.candidate.doi, AcquisitionSweep.Ingested.Source.Projected),
                None,
                Vector.empty
              )
            )
          )
      attempted.flatMap {
        case Right(published) =>
          published.warnings
            .foldLeft[Either[Problems, Unit]](Right(()))((before, warning) =>
              before.flatMap(_ => observations.warning(warning))
            )
            .map(_ =>
              AcquisitionSweep.Ingesting(
                AcquisitionSweep.Tried(before.tried.ingested :+ published.ingested, before.tried.failed),
                published.job
              )
            )
        case Left(problems) =>
          val missed = AcquisitionSweep.Failed(
            pick.candidate.doi,
            Ingester.issue(problems, messages),
            if problems.toVector.exists(Ingester.noCopy) then AcquisitionSweep.Failure.NoCopy
            else AcquisitionSweep.Failure.Other
          )
          observations
            .warning(Ingester.Text.failed(pick, problems, messages))
            .map(_ =>
              AcquisitionSweep
                .Ingesting(AcquisitionSweep.Tried(before.tried.ingested, before.tried.failed :+ missed), None)
            )
      }
    }

object Ingester:
  private def noCopy(problem: Problem): Boolean = problem match
    case AcquisitionSweep.Refused.NoLegalCopy(_) => true
    case _                                       => false

  private def issue(problems: Problems, answers: Answers): AcquisitionIssue =
    val problem = answers.wire(problems.head)
    AcquisitionIssue(
      AcquisitionIssue.Group.lift.carried(problem.group),
      AcquisitionIssue.Kind.lift.carried(problem.`case`),
      AcquisitionIssue.Text.lift.carried(Text.problems(problems, answers)),
      AcquisitionIssue.Value.Empty
    )

  private object Text extends Newtype[String, Pure]:
    def problems(problems: Problems, answers: Answers): T = carry(
      problems.toVector.map(problem => answers.wire(problem).text.shown).mkString("; ")
    )
    def failed(pick: AcquisitionSweep.Picked, problems: Problems, answers: Answers): RunJobs.Warning =
      RunJobs.Warning.lift.carried(
        carry(
          s"ingest: ${pick.candidate.doi.shown} not ingested, queued instead — ${unwrap(Text.problems(problems, answers))}"
        )
      )
