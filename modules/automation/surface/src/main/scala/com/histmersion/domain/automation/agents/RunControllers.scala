package com.histmersion
package domain.automation.agents

import api.automation.agents.{AgentState, RunInfo}
import api.automation.models.ProbeInfo
import domain.automation.models.{Budgets, ModelRef}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.paging.Paging
import domain.kernel.principal.Principal
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.registry.RequestedCreator
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.Transformer
import io.scalaland.chimney.dsl.*

import java.time.{Clock, Instant, LocalDate, ZoneOffset}
import java.time.temporal.ChronoUnit
import java.util.Locale

import scala.util.Try

final class RunControllers(
    runs: RunService,
    journal: StepJournal,
    engine: Engine,
    supervisor: RunSupervisor,
    budgets: RunControllers.Defaults,
    limits: Live[Scratch.Limits],
    reading: Live[RunRead.Settings],
    clock: Clock,
    comparisons: Vector[OutputComparison] = Vector.empty
):
  def start(asked: RunInfo.Start, starter: Principal)(using Creator): Either[Problems, RunInfo] =
    for
      _ <- RunControllers.budget(asked.budgetUsd, asked.budgetTokens)
      base <- AgentStateControllers.document(
        AgentState.Value.lift.carried(asked.params.getOrElse(RunInfo.Document("{}"))),
        limits.current
      )
      options <- RunOptionsParser.started(asked, RunJobs.Document.lift.carried(base))
      params <- AgentStateControllers.document(AgentState.Value.lift.carried(options), limits.current)
      caps <- budgets.defaults(RunJobs.Pipeline.lift.carried(asked.pipeline))
      parent <- asked.parent.fold[Either[Problems, Option[Id[RunJobs.Row]]]](Right(None))(id =>
        runs.found(Id.lift[RunJobs.Row].carried(id)).map(found => Some(found.row.id))
      )
      lease <- held
      record <- engine.start(
        lease,
        RunService.Request(
          pipeline = RunJobs.Pipeline.lift.carried(asked.pipeline),
          target = RunJobs.Target.lift.carried(asked.target),
          params = RunJobs.Document.lift.carried(params),
          dry = if asked.dryRun.contains(RunInfo.Dry(literal = true)) then RunJobs.Dry.Yes else RunJobs.Dry.No,
          starter = Some(starter),
          specification = RunJobs.Specification.empty
            .modify(_.model)
            .setTo(asked.model.map(RunJobs.Model.lift.carried(_)))
            .modify(_.budgetUsd)
            .setTo(
              Some(
                asked.budgetUsd
                  .map(RunJobs.BudgetUsd.lift.carried(_))
                  .getOrElse(RunJobs.BudgetUsd.lift.carried(caps.usd))
              )
            )
            .modify(_.budgetTokens)
            .setTo(
              Some(
                asked.budgetTokens
                  .map(RunJobs.BudgetTokens.lift.carried(_))
                  .getOrElse(RunJobs.BudgetTokens.lift.carried(caps.tokens))
              )
            )
            .modify(_.acquireItem)
            .setTo(asked.acquireItem.map(RunJobs.AcquireItem.lift.carried(_)))
            .modify(_.goal)
            .setTo(asked.goal.map(RunJobs.Goal.lift.carried(_)))
            .modify(_.parent)
            .setTo(parent)
            .modify(_.origin)
            .setTo(Some(RunJobs.Origin("person")))
        )
      )
      answer <- shown(record)
    yield
      supervisor.awaken()
      answer

  def list(
      status: Option[RunInfo.Status],
      pipeline: Option[RunInfo.Pipeline],
      goal: Option[RunInfo.Goal]
  ): Either[Problems, Vector[RunInfo]] =
    listed(
      RunInfo.ListQuery.empty
        .modify(_.status)
        .setTo(status.map(Vector(_)))
        .modify(_.pipeline)
        .setTo(pipeline.map(Vector(_)))
        .modify(_.goal)
        .setTo(goal)
    ).map(_.runs)

  def listed(asked: RunInfo.ListQuery): Either[Problems, RunInfo.Listed] =
    RunControllers
      .query(asked, clock.instant())
      .flatMap(query =>
        RunRead(runs, journal).listed(query, reading.current, engine.pipelines).map(RunControllers.page)
      )

  def counts(asked: Vector[RunInfo.Status]): Either[Problems, RunInfo.Counts] = RunControllers.counted(asked, runs)

  def show(id: RunInfo.Id): Either[Problems, RunInfo.Detail] =
    for
      record <- runs.found(Id.lift[RunJobs.Row].carried(id))
      attempts <- journal.attempts(record.row.id)
    yield RunInfo.Detail(RunControllers.wire(record, attempts), attempts.map(RunControllers.step))

  def state(id: RunInfo.Id): Either[Problems, RunInfo] = runs.found(Id.lift[RunJobs.Row].carried(id)).flatMap(shown)

  def compare(ids: Vector[RunInfo.Id]): Either[Problems, RunInfo.StatusReply] =
    for
      _ <- Either.cond(
        ids.distinct.size >= 2 && ids.distinct.size == ids.size,
        (),
        NonEmptyVector.one(RunControllers.Refused.Comparison)
      )
      read <- ids.foldLeft[Either[Problems, Vector[RunControllers.Read]]](Right(Vector.empty))((before, id) =>
        for done <- before; next <- compared(id) yield done :+ next
      )
      details = read.map(_.detail)
      _ <- Either.cond(
        details.map(value => (value.run.pipeline, value.run.target)).distinct.size == 1,
        (),
        NonEmptyVector.one(RunControllers.Refused.Comparison)
      )
    yield RunInfo.StatusReply(details, None, outputs(read))

  private def compared(id: RunInfo.Id): Either[Problems, RunControllers.Read] =
    for
      record <- runs.found(Id.lift[RunJobs.Row].carried(id))
      attempts <- journal.attempts(record.row.id)
    yield RunControllers.Read(record, attempts)

  private def outputs(read: Vector[RunControllers.Read]): Option[RunInfo.Compared] =
    read.headOption
      .flatMap(first => OutputComparison.of(comparisons, first.record.row.pipeline, read.map(_.run)))
      .map(_.transformInto[RunInfo.Compared])

  def status(asked: RunInfo.StatusQuery): Either[Problems, RunInfo.StatusReply] =
    (asked.compare.filter(_.nonEmpty), asked.id) match
      case (Some(runs), _)  => compare(runs)
      case (None, Some(id)) => show(id).map(value => RunInfo.StatusReply(Vector(value), None, None))
      case (None, None)     =>
        listed(
          asked.filter
            .getOrElse(RunInfo.ListQuery.empty)
            .modify(_.status)
            .using(current => asked.status.map(Vector(_)).orElse(current))
            .modify(_.pipeline)
            .using(current => asked.pipeline.map(Vector(_)).orElse(current))
            .modify(_.goal)
            .using(current => asked.goal.orElse(current))
        ).map(values =>
          RunInfo.StatusReply(values.runs.map(value => RunInfo.Detail(value, Vector.empty)), Some(values.page), None)
        )

  def control(id: RunInfo.Id, action: Engine.Action, asked: RunInfo.Resume)(using Creator): Either[Problems, RunInfo] =
    for
      _ <- RunControllers.budget(asked.budgetUsd, asked.budgetTokens)
      lease <- held
      record <- engine.control(
        lease,
        Id.lift[RunJobs.Row].carried(id),
        action,
        Engine.Budget(
          asked.budgetUsd.map(RunJobs.BudgetUsd.lift.carried(_)),
          asked.budgetTokens.map(RunJobs.BudgetTokens.lift.carried(_))
        )
      )
      answer <- shown(record)
    yield
      supervisor.awaken()
      answer

  private def held: Either[Problems, Lease] =
    supervisor.lease.toRight(NonEmptyVector.one(RunControllers.Refused.Unavailable))

  private def shown(record: RunService.Record): Either[Problems, RunInfo] =
    journal
      .summaries(Vector(record.row.id))
      .map(summaries => RunControllers.wire(record, summaries.getOrElse(record.row.id, StepSummary.empty)))

object RunControllers:
  final private case class Read(record: RunService.Record, attempts: Vector[StepAttempt]):
    def detail: RunInfo.Detail = RunInfo.Detail(wire(record, attempts), attempts.map(step))
    def run: OutputComparison.Run =
      OutputComparison.Run(record.row.id, OutputComparison.Label.lift.carried(Short.of(record)), attempts)

  private object Short extends Newtype[String, Pure]:
    private[RunControllers] def of(record: RunService.Record): T = carry(record.row.id.shown.take(8))

  private enum Matching derives CanEqual:
    case Folded, Exact
  private enum Side derives CanEqual:
    case Start, End
  private object Moment extends Newtype[Instant, Pure]:
    private[RunControllers] def of(instant: Instant): T = carry(instant)
  private object Words extends Newtype[String, Pure]:
    private[RunControllers] def parts[A](values: Option[Vector[A]], matching: Matching)(using
        target: Newtype.Lift[A, String, Pure]
    ): Vector[A] =
      values.toVector.flatten
        .flatMap(value =>
          unwrap(lift.carried(value))
            .split(',')
            .toVector
            .map(_.trim)
            .filter(_.nonEmpty)
            .map(part =>
              target.carried(carry(if matching == Matching.Folded then part.toLowerCase(Locale.ROOT) else part))
            )
        )
        .distinct
    private[RunControllers] def trimmed[A](value: Option[A])(using target: Newtype.Lift[A, String, Pure]): Option[A] =
      value.flatMap(value =>
        Option.when(unwrap(lift.carried(value)).trim.nonEmpty)(target.carried(carry(unwrap(lift.carried(value)).trim)))
      )

  private def bound(
      value: Option[RunInfo.TimeBound],
      side: Side,
      now: Instant
  ): Either[Problems, Option[RunJobs.Stamp]] =
    Words.trimmed(value) match
      case None        => Right(None)
      case Some(value) =>
        val raw = value.shown.trim
        val relative = "([0-9]+)([dhm])".r
        val parsed = raw.toLowerCase(Locale.ROOT) match
          case relative(number: String, unit: String) =>
            Try(
              now.minus(
                number.toLong,
                unit match
                  case "d" => ChronoUnit.DAYS
                  case "h" => ChronoUnit.HOURS
                  case _   => ChronoUnit.MINUTES
              )
            ).toOption
          case _ =>
            Try(Instant.parse(raw)).toOption.orElse(Try {
              val date = LocalDate.parse(raw)
              (if side == Side.End then date.plusDays(1) else date).atStartOfDay(ZoneOffset.UTC).toInstant
            }.toOption)
        parsed
          .map(at => Some(RunJobs.Stamp.lift.carried(Moment.of(at))))
          .toRight(NonEmptyVector.one(Refused.UnreadableTime(value)))

  private def counted(asked: Vector[RunInfo.Status], runs: RunService): Either[Problems, RunInfo.Counts] =
    Words
      .parts(Some(asked), Matching.Folded)
      .foldLeft[Either[Problems, Vector[RunState]]](Right(Vector.empty)) { (before, value) =>
        before.flatMap(chosen =>
          RunState
            .parsed(RunState.Wire.lift.carried(value))
            .map(chosen :+ _)
            .toRight(NonEmptyVector.one(Refused.UnknownStatus(value)))
        )
      }
      .flatMap { chosen =>
        val wanted = if chosen.isEmpty then RunState.values.toVector else chosen.distinct
        runs.counted(wanted.toSet).map { found =>
          val states = wanted
            .sortBy(_.wire)
            .map(state =>
              RunInfo.StateCount(
                RunInfo.Status.lift.carried(state.wire),
                Tally.of(found.getOrElse(state, RunJobs.Count.none))
              )
            )
          RunInfo.Counts(Tally.total(found.values.toVector), states)
        }
      }

  private object Tally extends Newtype[Long, Pure]:
    private[RunControllers] def of(count: RunJobs.Count): RunInfo.Count = bounded(unwrap(lift.carried(count)))
    private[RunControllers] def total(counts: Vector[RunJobs.Count]): RunInfo.Count =
      bounded(counts.map(count => unwrap(lift.carried(count))).sum)
    private def bounded(count: Long): RunInfo.Count =
      RunInfo.Count.lift.carried(Whole.of(count.min(Int.MaxValue.toLong).toInt))

  private object Whole extends Newtype[Int, Pure]:
    private[RunControllers] def of(count: Int): Whole.T = carry(count)

  private def query(asked: RunInfo.ListQuery, now: Instant): Either[Problems, RunRead.Query] =
    val states = Words.parts(asked.status, Matching.Folded)
    val origins = Words.parts(asked.origin, Matching.Folded)
    for
      _ <- states
        .find(value => RunState.parsed(RunState.Wire.lift.carried(value)).isEmpty)
        .fold[Either[Problems, Unit]](Right(()))(value => Left(NonEmptyVector.one(Refused.UnknownStatus(value))))
      _ <- origins
        .find(value => RunJobs.Origin.mode(Some(RunJobs.Origin.lift.carried(value))) == RunJobs.Origin.Mode.Unknown)
        .fold[Either[Problems, Unit]](Right(()))(value => Left(NonEmptyVector.one(Refused.UnknownOrigin(value))))
      since <- bound(asked.since, Side.Start, now)
      until <- bound(asked.until, Side.End, now)
      _ <- Either.cond(
        since.zip(until).forall((start, end) => Ordering[RunJobs.Stamp].lt(start, end)),
        (),
        NonEmptyVector.one(Refused.InvertedTime)
      )
    yield RunRead.Query(
      states.flatMap(value => RunState.parsed(RunState.Wire.lift.carried(value))).toSet,
      Words.parts(asked.pipeline, Matching.Folded).map(RunJobs.Pipeline.lift.carried(_)).toSet,
      Words.parts(asked.manager, Matching.Exact).map(RunJobs.Manager.lift.carried(_)).toSet,
      Words.trimmed(asked.goal).map(RunJobs.Goal.lift.carried(_)),
      Words.parts(asked.model, Matching.Exact).map(ModelRef.Wire.lift.carried(_)).toSet,
      Words.parts(asked.provider, Matching.Folded).map(ModelRef.Provider.lift.carried(_)).toSet,
      origins.map(RunJobs.Origin.lift.carried(_)).toSet,
      since = since,
      until = until,
      Words.trimmed(asked.subject).map(RunRead.Subject.lift.carried(_)),
      asked.limit.map(Paging.Asked.lift.carried(_)),
      before = asked.before.map(Id.lift[RunJobs.Row].carried(_)),
      upTo = asked.upTo.map(Id.lift[RunJobs.Row].carried(_))
    )

  private given Transformer[RunRead.StateCount, RunInfo.StateCount] = value =>
    value
      .into[RunInfo.StateCount]
      .withFieldComputed(_.status, value => RunInfo.Status.lift.carried(value.state.wire))
      .transform

  private def page(value: RunRead.Page): RunInfo.Listed = value
    .into[RunInfo.Listed]
    .withFieldComputed(_.runs, _.entries.map(entry => wire(entry.record, entry.summary)))
    .withFieldComputed(_.page, _.transformInto[RunInfo.Paging])
    .transform

  private given Transformer[Id[RunJobs.Row], RunInfo.Id] = value => RunInfo.Id.lift.carried(value)
  private given Transformer[RunJobs.Stamp, RunInfo.At] = value => RunInfo.At.lift.carried(value)
  private given Transformer[RunJobs.Entries, RunInfo.Document] = value => RunInfo.Document.lift.carried(value)
  private given Transformer[Checkpoint.Output, RunInfo.Document] = value => RunInfo.Document.lift.carried(value)
  private given Transformer[ModelRef.Wire, RunInfo.Model] = value => RunInfo.Model.lift.carried(value)
  private given Transformer[ToolName, RunInfo.Tool] = value => RunInfo.Tool.lift.carried(value)
  private given Transformer[StepAttempt.PromptHash, RunInfo.PromptHash] = value =>
    RunInfo.PromptHash.lift.carried(value)
  trait Defaults:
    def defaults(pipeline: RunJobs.Pipeline): Either[Problems, Budgets.PerRun]

  enum Refused extends Problem derives CanEqual:
    case Unavailable, Budget, Comparison
    case UnknownStatus(status: RunInfo.Status)
    case UnknownOrigin(origin: RunInfo.Origin)
    case UnreadableTime(value: RunInfo.TimeBound)
    case InvertedTime
    def outcome: Outcome = this match
      case Unavailable => Outcome.Unavailable
      case Budget | Comparison | UnknownStatus(_) | UnknownOrigin(_) | UnreadableTime(_) | InvertedTime => Outcome.Usage

  private def budget(usd: Option[RunInfo.BudgetUsd], tokens: Option[RunInfo.BudgetTokens]): Either[Problems, Unit] =
    Either.cond(
      usd.forall(value => RunInfo.BudgetUsd.admitted(value).isDefined) && tokens.forall(value =>
        RunInfo.BudgetTokens.admitted(value).isDefined
      ),
      (),
      NonEmptyVector.one(Refused.Budget)
    )

  def wire(record: RunService.Record, attempts: Vector[StepAttempt]): RunInfo =
    wire(record, StepSummary.of(attempts))

  def wire(record: RunService.Record, summary: StepSummary): RunInfo =
    record.row
      .into[RunInfo]
      .withFieldComputed(_.context, _.specification.transformInto[RunInfo.Context])
      .withFieldComputed(_.observed, _.observed.transformInto[RunInfo.Observed])
      .withFieldComputed(_.creator, row => RequestedCreator.creation(row.creator))
      .withFieldComputed(
        _.dryRun,
        row => if row.dry == RunJobs.Dry.Yes then RunInfo.Dry(literal = true) else RunInfo.Dry(literal = false)
      )
      .withFieldConst(_.usage, summary.usage.transformInto[ProbeInfo.Usage])
      .withFieldConst(_.costUsd, ProbeInfo.Usd.lift.carried(summary.cost))
      .withFieldRenamed(_.created, _.createdAt)
      .withFieldRenamed(_.updated, _.updatedAt)
      .transform

  def step(attempt: StepAttempt): RunInfo.Step = attempt
    .into[RunInfo.Step]
    .withFieldComputed(_.seq, _.checkpoint.seq.transformInto[RunInfo.Seq])
    .withFieldComputed(_.name, _.checkpoint.name.transformInto[RunInfo.Name])
    .withFieldComputed(
      _.status,
      value => StepState.wire(value.checkpoint.state).fold(RunInfo.Status("pending"))(RunInfo.Status.lift.carried(_))
    )
    .withFieldComputed(_.output, _.checkpoint.output.transformInto[RunInfo.Document])
    .withFieldComputed(_.kind, value => RunInfo.Kind.lift.carried(value.kind.wire))
    .withFieldRenamed(_.cost, _.costUsd)
    .transform
