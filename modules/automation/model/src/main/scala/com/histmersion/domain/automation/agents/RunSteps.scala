package com.histmersion
package domain.automation.agents

import domain.automation.approvals.{ApprovalService, DecisionState}
import domain.automation.models.{Message, ModelClient, ModelRef, ModelStep, Price, Usage}
import domain.automation.subjects.Approval
import domain.kernel.creator.Creator
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.database.SharedState
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.Scope

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock

import scala.annotation.tailrec
import scala.util.control.NonFatal

final class RunSteps(
    run: RunService.Record,
    lease: Lease,
    runs: RunService,
    journal: StepJournal,
    leases: LeaseService,
    clock: Clock,
    sequence: SharedState[Checkpoint.Seq],
    errors: RunSteps.Errors,
    control: Engine.Control = Engine.Control(),
    approvals: Option[RunApprovals] = None
)(using Creator):
  import RunSteps.*

  def progress: ModelClient.Progress = new ModelClient.Progress:
    private val measurements: SharedState[Vector[ModelClient.Span]] = SharedState(Vector.empty)
    def beat(): Unit = control.beat(RunJobs.Stamp.now(clock))
    override def spans: Vector[ModelClient.Span] = measurements.get()
    override def measured[A](cycle: ModelClient.Cycle)(work: => A): A =
      val started = RunJobs.Stamp.now(clock)
      try work
      finally
        val elapsed = RunJobs.Stamp.elapsed(since = started, now = RunJobs.Stamp.now(clock))
        val _ = measurements.updateAndGet(_ :+ ModelClient.Span(cycle, elapsed))

  def observations: Observations = new Observations:
    def warning(warning: RunJobs.Warning): Either[Problems, Unit] =
      runs.publishing(lease, run.row.id) { _ =>
        admitted.flatMap(_ =>
          runs
            .observed(lease, run.row.id)(
              _.modify(_.warnings)
                .using(warnings => if warnings.contains(warning) then warnings else warnings :+ warning)
            )
            .map(_ => ())
        )
      }

    def finished(progress: RunJobs.Progress, result: Option[RunJobs.Document]): Either[Problems, Unit] =
      runs.publishing(lease, run.row.id) { _ =>
        admitted.flatMap(_ =>
          runs
            .observed(lease, run.row.id)(
              _.modify(_.progress).setTo(Some(progress)).modify(_.result).setTo(result)
            )
            .map(_ => ())
        )
      }

  def answered(
      name: Checkpoint.Name,
      definition: AgentDefinition.Name,
      plugin: Creator.Plugin,
      workflow: Creator.Workflow
  ): Either[Problems, Creator] =
    journal.attempts(run.row.id).map { attempts =>
      val answer = StepAttempt
        .ordered(attempts)
        .reverseIterator
        .find(attempt =>
          attempt.checkpoint.name == name && attempt.checkpoint.state == StepState.Done &&
            attempt.kind == StepAttempt.Kind.Model
        )
      answer.fold[Creator](
        Creator.Automated(
          plugin = Creator.Part.Known(plugin),
          workflow = Creator.Part.Known(workflow),
          agent = Creator.Part.Known(Creator.Agent.RunModels(Creator.Definition.lift.parsed(definition).toOption)),
          surface = Creator.Part.Known(Creator.Surface.Internal)
        )
      )(_.creator(plugin, workflow, definition))
    }

  def authority: RunToken.Authority = new RunToken.Authority:
    def admitted(reads: Set[AgentTool.Contribution.Read]): Either[Problems, Set[AgentTool.Contribution.Read]] =
      leases.fenced(lease)(RunSteps.this.continuing).map(_ => reads)

    override def publishing[A](reads: Set[AgentTool.Contribution.Read])(
        work: => Either[Problems, A]
    ): Either[Problems, A] =
      runs.publishing(lease, run.row.id) { _ =>
        for
          _ <- admitted(reads)
          answer <- work
          _ <- leases.fenced(lease)(RunSteps.this.continuing)
        yield answer
      }

  def code[A](name: Checkpoint.Name, codec: Codec[A])(body: Writes -> Either[Problems, A]): Either[Halt, A] =
    codeAt(sequence.getAndUpdate(Checkpoint.Seq.after), name, codec)(body)

  def restored[A](name: Checkpoint.Name, codec: Codec[A])(fresh: => Either[Halt, A]): Either[Halt, A] =
    leases.fenced(lease)(admitted).left.map(Halt.Fail(_)).flatMap { _ =>
      replayed(sequence.get(), name, codec).flatMap {
        case Some(value) =>
          val _ = sequence.getAndUpdate(Checkpoint.Seq.after)
          Right(value)
        case None => fresh
      }
    }

  def fetched[C^, A, B](name: Checkpoint.Name, codec: Codec[B])(
      fetch: (Unit -> Either[Problems, A])^{C}
  )(publish: (A, Writes) -> Either[Problems, B]): Either[Halt, B] =
    val seq = sequence.getAndUpdate(Checkpoint.Seq.after)
    val started = RunJobs.Stamp.now(clock)
    control.entered(seq, started)
    leases.fenced(lease)(admitted).left.map(Halt.Fail(_)).flatMap { _ =>
      replayed(seq, name, codec).flatMap {
        case Some(value) => Right(value)
        case None        =>
          val fetched = try fetch(())
          catch case NonFatal(failure) => Left(errors.unexpected(failure))
          codeAt(seq, name, codec, Some(started))(writes => fetched.flatMap(value => publish(value, writes)))
      }
    }

  def folded[C^, S, K, R, A](
      name: Checkpoint.Name,
      fold: Fold[S, K, A],
      after: Option[(S -> Either[Halt, Unit])^{C}] = None
  )(
      fetch: (K -> Either[Problems, R])^{C}
  )(publish: (S, K, R, Writes) -> Either[Problems, S]): Either[Halt, A] =
    val seq = sequence.getAndUpdate(Checkpoint.Seq.after)
    val started = RunJobs.Stamp.now(clock)
    control.entered(seq, started)
    val loaded: Either[Problems, Fold.Published[S, A]] = runs.publishing(lease, run.row.id) { current =>
      stored(seq, name, fold.result).flatMap {
        case Some(value) =>
          if current.row.observed.continuation.exists(_.seq == RunJobs.Continuation.Seq.lift.carried(seq)) then
            Left(NonEmptyVector.one(Refused.ContinuationInvalid(seq, name)))
          else Right(Fold.Published.Completed[S, A](value))
        case None =>
          current.row.observed.continuation match
            case None =>
              Right(
                Fold.Published.More[S, A](
                  Fold.Progress(
                    fold.initial,
                    expected = None,
                    RunJobs.Continuation.Offset.start,
                    Vector.empty
                  )
                )
              )
            case Some(frame) =>
              for
                _ <- Either.cond(
                  frame.seq == RunJobs.Continuation.Seq.lift.carried(seq) &&
                    frame.name == RunJobs.Continuation.Name.lift.carried(name),
                  (),
                  NonEmptyVector.one(Refused.ContinuationInvalid(seq, name))
                )
                value <- fold.state
                  .read(Checkpoint.Output.lift.carried(frame.output))
                  .left
                  .map(why =>
                    NonEmptyVector.one(Refused.CheckpointUnread(seq, name, Checkpoint.Output.lift.carried(why)))
                  )
                _ <- Either.cond(
                  RunJobs.Continuation.Offset.remaining(frame.offset, fold.inputs).isDefined,
                  (),
                  NonEmptyVector.one(Refused.ContinuationInvalid(seq, name))
                )
              yield Fold.Published.More[S, A](
                Fold.Progress(
                  value,
                  Some(frame),
                  frame.offset,
                  frame.writes.map(Checkpoint.Output.lift.carried(_))
                )
              )
      }
    }
    loaded.left.map(Halt.Fail(_)).flatMap {
      case Fold.Published.Completed(value) => Right(value)
      case Fold.Published.More(progress)   =>
        RunJobs.Continuation.Offset
          .remaining(progress.offset, fold.inputs)
          .toRight(Halt.Fail(NonEmptyVector.one(Refused.ContinuationInvalid(seq, name))))
          .flatMap(inputs =>
            foldDelivered(progress, after)
              .flatMap(_ => foldRead(seq, name, fold, progress, inputs.toList, started, after)(fetch)(publish))
          )
    }

  def approval(
      name: Checkpoint.Name,
      codec: Codec[RunApprovals.Decided],
      proposed: ApprovalService.Proposed,
      mode: RunApprovals.Mode = RunApprovals.Mode.Configured
  )(using proposer: Creator): Either[Halt, RunApprovals.Decided] =
    val seq = sequence.getAndUpdate(Checkpoint.Seq.after)
    control.entered(seq, RunJobs.Stamp.now(clock))
    replayed(seq, name, codec).flatMap {
      case Some(value)                            => Right(value)
      case None if run.row.dry == RunJobs.Dry.Yes =>
        codeAt(seq, name, codec) { writes =>
          writes.write(Checkpoint.Output.lift.carried(proposed.payload))(
            Left(NonEmptyVector.one(Refused.ApprovalsUnavailable))
          )(
            RunApprovals.Decided(
              approved = RunApprovals.Approved.yes,
              approval = None,
              note = Some(ApprovalService.Note("dry run"))
            )
          )
        }
      case None =>
        runs
          .publishing(lease, run.row.id) { _ =>
            for
              _ <- admitted
              store <- approvals.toRight(NonEmptyVector.one(Refused.ApprovalsUnavailable))
              record <-
                if mode == RunApprovals.Mode.Manual then store.manual(run, seq, proposed)(using proposer)
                else store.open(run, seq, proposed)(using proposer)
            yield record
          }
          .left
          .map(Halt.Fail(_))
          .flatMap { record =>
            if record.state == DecisionState.Open then Left(Halt.Wait(record.id))
            else
              codeAt(seq, name, codec)(_ =>
                Right(
                  RunApprovals.Decided(
                    approved = RunApprovals.Approved.of(record.state),
                    approval = Some(record.id),
                    note = record.note
                  )
                )
              )
          }
    }

  def model[C^, A](name: Checkpoint.Name, codec: Codec[A], retries: StepState.MaxRetries)(
      call: (Feedback -> Either[Halt, Answered[A]])^{C}
  ): Either[Halt, A] = modelWithRound(name, codec, retries)((feedback, _) => call(feedback))

  def modelWithRound[C^, A](name: Checkpoint.Name, codec: Codec[A], retries: StepState.MaxRetries)(
      call: ((Feedback, Round) -> Either[Halt, Answered[A]])^{C}
  ): Either[Halt, A] =
    modelWithFallback(name, codec, retries)((feedback, round) => call(feedback, round).map(ModelAnswer.Judged(_)))

  def modelWithFallback[C^, A](name: Checkpoint.Name, codec: Codec[A], retries: StepState.MaxRetries)(
      call: ((Feedback, Round) -> Either[Halt, ModelAnswer[A]])^{C}
  ): Either[Halt, A] = modelAt(sequence.getAndUpdate(Checkpoint.Seq.after), name, codec, retries)(call)

  def codeBranch[A](name: Checkpoint.Name, codec: Codec[A])(body: Writes -> Either[Problems, A]): Branch[A] =
    new Branch[A]:
      def at(seq: Checkpoint.Seq): Either[Halt, A] = codeAt(seq, name, codec)(body)

  def modelBranch[C^, A](name: Checkpoint.Name, codec: Codec[A], retries: StepState.MaxRetries)(
      call: (Feedback -> Either[Halt, Answered[A]])^{C}
  ): Branch[A]^{C} = new Branch[A]:
    def at(seq: Checkpoint.Seq): Either[Halt, A] =
      modelAt(seq, name, codec, retries)((feedback, _) => call(feedback).map(ModelAnswer.Judged(_)))

  def modelBranchWithRound[C^, A](name: Checkpoint.Name, codec: Codec[A], retries: StepState.MaxRetries)(
      call: ((Feedback, Round) -> Either[Halt, Answered[A]])^{C}
  ): Branch[A]^{C} =
    modelBranchWithFallback(name, codec, retries)((feedback, round) => call(feedback, round).map(ModelAnswer.Judged(_)))

  def modelBranchWithFallback[C^, A](name: Checkpoint.Name, codec: Codec[A], retries: StepState.MaxRetries)(
      call: ((Feedback, Round) -> Either[Halt, ModelAnswer[A]])^{C}
  ): Branch[A]^{C} = new Branch[A]:
    def at(seq: Checkpoint.Seq): Either[Halt, A] = modelAt(seq, name, codec, retries)(call)

  def parallel[C^, A](steps: Vector[Branch[A]^{C}]): Either[Halt, Vector[A]] =
    val numbered = reserved(steps.size)
    val results = Scope.supervised {
      steps.zip(numbered).map((branch, seq) => Scope.fork(branch.at(seq))).map(_.join())
    }
    combined(results)

  private def reserved(count: Int): Vector[Checkpoint.Seq] =
    val before = sequence.getAndUpdate { next =>
      Checkpoint.Seq.reserved(next, count).lastOption.fold(next)(Checkpoint.Seq.after)
    }
    Checkpoint.Seq.reserved(before, count)

  private def replayed[A](seq: Checkpoint.Seq, name: Checkpoint.Name, codec: Codec[A]): Either[Halt, Option[A]] =
    stored(seq, name, codec).left.map(Halt.Fail(_))

  private def stored[A](seq: Checkpoint.Seq, name: Checkpoint.Name, codec: Codec[A]): Either[Problems, Option[A]] =
    admitted.flatMap(_ => journal.attempts(run.row.id)).flatMap { attempts =>
      val found = attempts
        .filter(attempt => attempt.checkpoint.seq == seq && attempt.checkpoint.state == StepState.Done)
        .lastOption
        .map(_.checkpoint)
      Checkpoint.replayed(found, name)(output => codec.read(output).left.map(Checkpoint.Output.lift.carried(_))) match
        case Checkpoint.Verdict.Fresh                      => Right(None)
        case Checkpoint.Verdict.Reuse(value)               => Right(Some(value))
        case Checkpoint.Verdict.Reordered(recorded, asked) =>
          Left(NonEmptyVector.one(Refused.Reordered(seq, recorded = recorded, asked = asked)))
        case Checkpoint.Verdict.Unreadable(name, why) =>
          Left(NonEmptyVector.one(Refused.CheckpointUnread(seq, name, why)))
    }

  private def admitted: Either[Problems, Unit] =
    control.admitted.flatMap(_ => running)

  private def continuing: Either[Problems, Unit] =
    control.continuing.flatMap(_ => running)

  private def running: Either[Problems, Unit] =
    runs.found(run.row.id).flatMap { current =>
      Either.cond(current.state == RunState.Running, (), NonEmptyVector.one(StepJournal.Refused.NotRunning(run.row.id)))
    }

  private def next(seq: Checkpoint.Seq): Either[Problems, StepState.Attempt] =
    journal.attempts(run.row.id).map { attempts =>
      StepState.Attempt.next(
        attempts.filter(_.checkpoint.seq == seq).map(_.attempt).maxOption.getOrElse(StepState.Attempt.none)
      )
    }

  private def foldDelivered[C^, S](
      progress: Fold.Progress[S],
      after: Option[(S -> Either[Halt, Unit])^{C}]
  ): Either[Halt, Unit] =
    if progress.expected.isEmpty then Right(())
    else
      try
        leases
          .fenced(lease)(continuing)
          .left
          .map(Halt.Fail(_))
          .flatMap(_ => after.fold[Either[Halt, Unit]](Right(()))(_(progress.value)))
      catch case NonFatal(failure) => Left(Halt.Fail(errors.unexpected(failure)))

  @tailrec private def foldRead[C^, S, K, R, A](
      seq: Checkpoint.Seq,
      name: Checkpoint.Name,
      fold: Fold[S, K, A],
      progress: Fold.Progress[S],
      pending: List[K],
      started: RunJobs.Stamp,
      after: Option[(S -> Either[Halt, Unit])^{C}]
  )(fetch: (K -> Either[Problems, R])^{C})(
      publish: (S, K, R, Writes) -> Either[Problems, S]
  ): Either[Halt, A] =
    fold.decision(progress.value) match
      case Fold.Decision.Done => foldFinished(seq, name, fold, progress, started)
      case Fold.Decision.More =>
        pending match
          case Nil           => foldFinished(seq, name, fold, progress, started)
          case input :: tail =>
            val fetched = try leases.fenced(lease)(admitted).flatMap(_ => fetch(input))
            catch case NonFatal(failure) => Left(errors.unexpected(failure))
            val result: Either[Problems, Fold.Published[S, A]] = try
              fetched.flatMap { read =>
                val writes = Writes(run.row.dry, lease, leases, SharedState(progress.writes))
                runs.publishing(lease, run.row.id) { current =>
                  for
                    _ <- continuing
                    completed <- stored(seq, name, fold.result)
                    next <- completed match
                      case Some(value) => Right(Fold.Published.Completed[S, A](value))
                      case None        =>
                        for
                          _ <- Either.cond(
                            current.row.observed.continuation == progress.expected,
                            (),
                            NonEmptyVector.one(StepJournal.Refused.Concurrent(run.row.id, seq))
                          )
                          value <- publish(progress.value, input, read, writes)
                          _ <- continuing
                          offset <- RunJobs.Continuation.Offset
                            .next(progress.offset)
                            .toRight(NonEmptyVector.one(Refused.ContinuationInvalid(seq, name)))
                          frame = RunJobs.Continuation(
                            RunJobs.Continuation.Seq.lift.carried(seq),
                            RunJobs.Continuation.Name.lift.carried(name),
                            RunJobs.Document.lift.carried(fold.state.write(value)),
                            writes.outputs.map(RunJobs.Document.lift.carried(_)),
                            offset
                          )
                          saved <- runs.observed(lease, run.row.id)(_.modify(_.continuation).setTo(Some(frame)))
                          retained <- saved.row.observed.continuation
                            .toRight(NonEmptyVector.one(Refused.ContinuationInvalid(seq, name)))
                        yield Fold.Published.More[S, A](
                          Fold.Progress(
                            value,
                            Some(retained),
                            retained.offset,
                            retained.writes.map(Checkpoint.Output.lift.carried(_))
                          )
                        )
                  yield next
                }
              }
            catch case NonFatal(failure) => Left(errors.unexpected(failure))
            result match
              case Left(problems) =>
                codeAt(seq, name, fold.result, Some(started), progress.writes)(_ => Left(problems))
              case Right(Fold.Published.Completed(value)) => Right(value)
              case Right(Fold.Published.More(next))       =>
                control.beat(RunJobs.Stamp.now(clock))
                foldDelivered(next, after) match
                  case Left(halt) => Left(halt)
                  case Right(_)   => foldRead(seq, name, fold, next, tail, started, after)(fetch)(publish)

  private def foldFinished[S, K, A](
      seq: Checkpoint.Seq,
      name: Checkpoint.Name,
      fold: Fold[S, K, A],
      progress: Fold.Progress[S],
      started: RunJobs.Stamp
  ): Either[Halt, A] = codeAt(seq, name, fold.result, Some(started), progress.writes) { _ =>
    for
      current <- runs.found(run.row.id)
      _ <- Either.cond(
        current.row.observed.continuation == progress.expected,
        (),
        NonEmptyVector.one(StepJournal.Refused.Concurrent(run.row.id, seq))
      )
      _ <- runs.observed(lease, run.row.id)(_.modify(_.continuation).setTo(None))
    yield fold.finish(progress.value)
  }

  private def codeAt[A](
      seq: Checkpoint.Seq,
      name: Checkpoint.Name,
      codec: Codec[A],
      startedAt: Option[RunJobs.Stamp] = None,
      seedWrites: Vector[Checkpoint.Output] = Vector.empty
  )(
      body: Writes -> Either[Problems, A]
  ): Either[Halt, A] =
    control.entered(seq, RunJobs.Stamp.now(clock))
    replayed(seq, name, codec).flatMap {
      case Some(value) => Right(value)
      case None        =>
        val started = startedAt.getOrElse(RunJobs.Stamp.now(clock))
        val writes = Writes(run.row.dry, lease, leases, SharedState(seedWrites))
        var attempted = Option.empty[StepState.Attempt]
        val result = try
          runs
            .publishing(lease, run.row.id) { _ =>
              for
                _ <- admitted
                attempt <- next(seq)
                value <-
                  attempted = Some(attempt)
                  body(writes)
                _ <- continuing
                _ <- journal.record(
                  lease,
                  record(
                    seq,
                    name,
                    attempt,
                    StepAttempt.Kind.Code,
                    codec.write(value),
                    state = StepState.Done,
                    started = started,
                    error = None,
                    writes = writes.recorded,
                    observed = None
                  )
                )
              yield value
            }
        catch
          case NonFatal(failure) =>
            val problems = errors.unexpected(failure)
            Left(problems)
        (result, attempted) match
          case (Left(problems), Some(attempt)) =>
            runs
              .publishing(lease, run.row.id) { _ =>
                continuing.flatMap(_ =>
                  journal.record(
                    lease,
                    record(
                      seq,
                      name,
                      attempt,
                      StepAttempt.Kind.Code,
                      Checkpoint.Output("null"),
                      state = StepState.Failed,
                      started = started,
                      error = Some(errors.failed(problems)),
                      writes = writes.recorded,
                      observed = None,
                      errorEntries = Some(errors.entries(problems))
                    )
                  )
                )
              }
              .left
              .map(Halt.Fail(_))
              .flatMap(_ => Left(Halt.Fail(problems)))
          case (Left(problems), _) => Left(Halt.Fail(problems))
          case (Right(value), _)   => Right(value)
    }

  private def modelAt[C^, A](
      seq: Checkpoint.Seq,
      name: Checkpoint.Name,
      codec: Codec[A],
      retries: StepState.MaxRetries
  )(
      call: ((Feedback, Round) -> Either[Halt, ModelAnswer[A]])^{C}
  ): Either[Halt, A] =
    control.entered(seq, RunJobs.Stamp.now(clock))
    replayed(seq, name, codec).flatMap {
      case Some(value) => Right(value)
      case None        =>
        journal.attempts(run.row.id).left.map(Halt.Fail(_)).flatMap { attempts =>
          val previous = attempts.filter(_.checkpoint.seq == seq).lastOption
          val recorded = previous.fold(StepState.Attempt.none)(_.attempt)
          iterate(seq, name, codec, retries, Feedback.empty, recorded = recorded, judged = recorded)(call)
        }
    }

  @tailrec private def iterate[C^, A](
      seq: Checkpoint.Seq,
      name: Checkpoint.Name,
      codec: Codec[A],
      retries: StepState.MaxRetries,
      feedback: Feedback,
      recorded: StepState.Attempt,
      judged: StepState.Attempt
  )(call: ((Feedback, Round) -> Either[Halt, ModelAnswer[A]])^{C}): Either[Halt, A] =
    val started = RunJobs.Stamp.now(clock)
    val checked = leases.fenced(lease)(admitted.flatMap(_ => next(seq))).left.map(Halt.Fail(_))
    val result = checked.flatMap { attempt =>
      Either
        .cond(
          StepState.Attempt.modelCallAllowed(attempt = attempt, recorded = recorded, retries),
          (),
          Halt.Fail(NonEmptyVector.one(Refused.Unsettled(name)))
        )
        .flatMap(_ => call(feedback, Round.of(StepState.Attempt.next(judged), retries)))
        .flatMap { returned =>
          val observed: Answered[A] = returned match
            case ModelAnswer.Judged(answer)             => answer
            case ModelAnswer.Limited(details, problems) =>
              Answered(Left(Feedback.lift.carried(errors.failed(problems))), details)
          val failure = observed.validation.left.toOption
          val output =
            observed.validation.fold(_ => observed.rejectedOutput.getOrElse(Checkpoint.Output("null")), codec.write)
          runs
            .publishing(lease, run.row.id) { _ =>
              continuing.flatMap { _ =>
                val warnings = observed.validation.toOption.toVector.flatMap(codec.warnings)
                warnings
                  .foldLeft[Either[Problems, Unit]](Right(()))((before, warning) =>
                    before.flatMap(_ => observations.warning(warning))
                  )
                  .flatMap(_ =>
                    journal.record(
                      lease,
                      record(
                        seq,
                        name,
                        attempt,
                        StepAttempt.Kind.Model,
                        output,
                        state = if failure.isDefined then StepState.Failed else StepState.Done,
                        started = started,
                        error = failure.map(why =>
                          if observed.halt.nonEmpty then StepAttempt.Error.lift.carried(why)
                          else observed.problems.fold(StepAttempt.Error.lift.carried(why))(errors.failed)
                        ),
                        writes = None,
                        observed = Some(observed.details),
                        errorEntries = returned match
                          case ModelAnswer.Limited(_, problems) => Some(errors.entries(problems))
                          case ModelAnswer.Judged(_)            =>
                            observed.halt
                              .flatMap {
                                case Halt.Pause(problems, _) => Some(errors.entries(problems))
                                case Halt.Fail(problems)     => Some(errors.entries(problems))
                                case Halt.Cancel             => None
                                case Halt.Wait(_)            => None
                              }
                              .orElse(observed.problems.map(errors.entries))
                      )
                    )
                  )
              }
            }
            .left
            .map(Halt.Fail(_))
            .map(_ => returned)
        }
    }
    result match
      case Left(halt)                       => Left(halt)
      case Right(ModelAnswer.Limited(_, _)) =>
        iterate(seq, name, codec, retries, feedback, recorded = recorded, judged = judged)(call)
      case Right(ModelAnswer.Judged(Answered(_, _, Some(halt), _, _)))      => Left(halt)
      case Right(ModelAnswer.Judged(Answered(Right(value), _, None, _, _))) => Right(value)
      case Right(ModelAnswer.Judged(Answered(Left(why), _, None, _, _)))
          if StepState.Attempt.retries(StepState.Attempt.next(judged), retries) =>
        iterate(seq, name, codec, retries, why, recorded = recorded, judged = StepState.Attempt.next(judged))(call)
      case Right(ModelAnswer.Judged(Answered(Left(why), _, None, _, problems))) =>
        Left(Halt.Fail(problems.getOrElse(NonEmptyVector.one(Refused.Invalid(name, why)))))

  private def record(
      seq: Checkpoint.Seq,
      name: Checkpoint.Name,
      attempt: StepState.Attempt,
      kind: StepAttempt.Kind,
      output: Checkpoint.Output,
      state: StepState,
      started: RunJobs.Stamp,
      error: Option[StepAttempt.Error],
      writes: Option[Checkpoint.Output],
      observed: Option[Details],
      errorEntries: Option[RunJobs.Entries] = None
  ): StepAttempt =
    StepAttempt(
      run = run.row.id,
      checkpoint = Checkpoint(seq, name, state, output),
      attempt = attempt,
      kind = kind,
      model = observed.flatMap(_.model),
      actualModel = observed.flatMap(_.actualModel),
      usage = observed.fold(Usage.none)(_.usage),
      cost = observed.fold(Price.Usd.none)(_.cost),
      error = error,
      started = started,
      finished = RunJobs.Stamp.now(clock),
      wouldWrite = writes,
      firstCallTokens = observed.flatMap(_.firstCallTokens),
      turns = observed.flatMap(_.turns),
      trace = observed.fold(Vector.empty[StepAttempt.Message])(_.trace),
      promptHash = observed.flatMap(_.promptHash),
      errorEntries = errorEntries
    )

object RunSteps:
  enum Round derives CanEqual:
    case More, Last

  object Round:
    private[agents] def of(attempt: StepState.Attempt, retries: StepState.MaxRetries): Round =
      if StepState.Attempt.retries(attempt, retries) then Round.More else Round.Last

  trait Observations:
    def warning(warning: RunJobs.Warning): Either[Problems, Unit]
    def finished(progress: RunJobs.Progress, result: Option[RunJobs.Document]): Either[Problems, Unit]

  trait Errors:
    def failed(problems: Problems): StepAttempt.Error
    def entries(problems: Problems): RunJobs.Entries
    def unexpected(failure: Throwable): Problems

  trait Codec[A]:
    def read(output: Checkpoint.Output): Either[Feedback, A]
    def write(value: A): Checkpoint.Output
    def warnings(value: A): Vector[RunJobs.Warning] =
      val _ = value
      Vector.empty

  trait Fold[S, K, A]:
    def inputs: Vector[K]
    def initial: S
    def state: Codec[S]
    def result: Codec[A]
    def decision(value: S): Fold.Decision
    def finish(value: S): A

  object Fold:
    enum Decision derives CanEqual:
      case More, Done
    final private[agents] case class Progress[S](
        value: S,
        expected: Option[RunJobs.Continuation],
        offset: RunJobs.Continuation.Offset,
        writes: Vector[Checkpoint.Output]
    )
    private[agents] enum Published[S, A]:
      case More(progress: Progress[S])
      case Completed(value: A)

  trait Branch[A]:
    def at(seq: Checkpoint.Seq): Either[Halt, A]

  type Feedback = Feedback.T
  object Feedback extends Newtype[String, Pure]:
    def empty: Feedback = Feedback("")
    def retried(
        original: Message.Text,
        feedback: Feedback,
        previous: Option[Message.Text],
        limits: ModelStep.Retry
    ): Message.Text =
      if feedback == empty then original
      else
        val points = ModelStep.Points
          .retained(
            limits.points,
            unwrap(feedback).linesIterator.map(point => Message.Text.lift.carried(carry(point))).toVector
          )
          .map(point => s"- ${unwrap(lift.carried(point))}")
          .mkString("\n")
        val rejected = previous
          .flatMap(ModelStep.Chars.retained(limits.previousAnswerChars, _))
          .map(value => unwrap(lift.carried(value)))
        val retry = rejected match
          case None =>
            "\n\nYour previous answer was rejected by validation:\n" + points + "\nAnswer again, fixing every point."
          case Some(answer) =>
            "\n\nYour previous answer, below, was rejected by validation for these points only:\n" + points +
              "\nEverything else in it stands. Do not repeat your lookups: return the same answer with exactly " +
              "these points fixed.\n\n<previous-answer>\n" + answer.replace(
                "</previous-answer>",
                "</ previous-answer>"
              ) +
              "\n</previous-answer>"
        Message.Text.lift.carried(carry(unwrap(lift.carried(original)) + retry))

  enum Halt derives CanEqual:
    case Cancel
    case Fail(problems: Problems)
    case Pause(problems: Problems, resumeAt: Option[RunJobs.Stamp] = None)
    case Wait(approval: Approval.Id)

  final case class Details(
      model: Option[ModelRef.Wire],
      actualModel: Option[ModelRef.Wire],
      usage: Usage,
      cost: Price.Usd,
      firstCallTokens: Option[Usage.Tokens],
      turns: Option[StepAttempt.Turns],
      trace: Vector[StepAttempt.Message],
      promptHash: Option[StepAttempt.PromptHash] = None
  ) derives CanEqual

  final case class Rejection(feedback: Feedback, problems: Option[Problems])

  object Rejection:
    def plain(feedback: Feedback): Rejection = Rejection(feedback, None)

  final case class Answered[A](
      validation: Either[Feedback, A],
      details: Details,
      halt: Option[Halt] = None,
      rejectedOutput: Option[Checkpoint.Output] = None,
      problems: Option[Problems] = None
  )

  enum ModelAnswer[A]:
    case Judged(answer: Answered[A])
    case Limited(details: Details, problems: Problems)

  final class Writes private[agents] (
      dry: RunJobs.Dry,
      lease: Lease,
      leases: LeaseService,
      skipped: SharedState[Vector[Checkpoint.Output]]
  ):
    def write[A](payload: Checkpoint.Output)(perform: => Either[Problems, A])(simulated: => A): Either[Problems, A] =
      if dry == RunJobs.Dry.No then leases.fenced(lease)(perform)
      else
        val _ = skipped.updateAndGet(_ :+ payload)
        Right(simulated)

    private[agents] def recorded: Option[Checkpoint.Output] = Checkpoint.Output.collected(skipped.get())
    private[agents] def outputs: Vector[Checkpoint.Output] = skipped.get()

  enum Refused extends Problem derives CanEqual:
    case ApprovalsUnavailable
    case Reordered(seq: Checkpoint.Seq, recorded: Checkpoint.Name, asked: Checkpoint.Name)
    case CheckpointUnread(seq: Checkpoint.Seq, name: Checkpoint.Name, why: Checkpoint.Output)
    case ContinuationInvalid(seq: Checkpoint.Seq, name: Checkpoint.Name)
    case Invalid(name: Checkpoint.Name, why: Feedback)
    case Declined(name: Checkpoint.Name, why: Feedback, problems: Problems)
    case Unsettled(name: Checkpoint.Name)

    def outcome: Outcome = Outcome.Fault

  def combined[A](results: Vector[Either[Halt, A]]): Either[Halt, Vector[A]] =
    val halts = results.collect { case Left(halt) => halt }
    halts
      .find(_ == Halt.Cancel)
      .orElse(halts.find {
        case Halt.Fail(_)                                  => true
        case Halt.Cancel | Halt.Pause(_, _) | Halt.Wait(_) => false
      })
      .orElse(halts.headOption)
      .toLeft(results.collect { case Right(value) => value })
