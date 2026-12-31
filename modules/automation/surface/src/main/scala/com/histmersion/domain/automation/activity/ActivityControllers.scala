package com.histmersion
package domain.automation.activity

import api.automation.activity.ActivityPage
import api.automation.activity.ActivityPage.Entry as Wire
import api.kernel.problem.Problem as WireProblem
import domain.automation.agents.{RunService, RunState}
import domain.automation.approvals.ApprovalService
import domain.automation.subjects.{AgentRun, Approval, Goal}
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.jobs.{Job, JobService, RunJobs}
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock

import scala.annotation.tailrec

final class ActivityControllers(
    jobs: JobService,
    runs: Option[RunService],
    queues: QueueService,
    approvals: ApprovalService,
    limits: Timeline.Limits,
    clock: Clock
):
  import ActivityControllers.*

  def page(asked: ActivityPage.Asked)(using granted: Granted.ResearchRead): Either[Problems, ActivityPage] =
    val _ = granted
    val now = Timeline.At.now(clock)
    val weekAgo = Timeline.At.weekBefore(now)
    for
      query <- ActivityControllers.query(asked, limits, now)
      started <- runs.fold[Either[Problems, Vector[RunService.Record]]](Right(Vector.empty))(_.listed)
      logged <- queues.listed(QueueItem.List.Log)
      decided <- approvals.snapshot
      fetched <- jobsOf(query)
      tally <- jobs.counts
      failed <- failedJobs(weekAgo, None, Vector.empty)
    yield
      val runIds = started.map(record => Words.of(record.row.id.shown)).toSet
      val runGoals =
        started.flatMap(record => goalOf(record.row).map(goal => Words.of(record.row.id.shown) -> goal)).toMap
      val runEntries = started.map(run)
      val candidates = runEntries ++ fetched._1.map(job) ++
        logged.filter(_.status != QueueItem.Status.Note).map(log(_, runIds)) ++
        decided.filter(person).map(decision(_, runGoals))
      val activity = query.page(candidates, fetched._2)
      val counts =
        Timeline.Counts.of(runEntries ++ failed.map(job), weekAgo).adding(Timeline.Count.lift.carried(tally.running))
      ActivityPage(
        entries = activity.entries.map(_.shown),
        next = activity.next.map(cursor => ActivityPage.Cursor.lift.carried(Timeline.Cursor.Text.of(cursor))),
        counts = ActivityPage.Counts(
          running = ActivityPage.Count.lift.carried(counts.running),
          problemsWeek = ActivityPage.Count.lift.carried(counts.problemsWeek)
        )
      )

  private def jobsOf(query: Timeline.Query): Either[Problems, (Vector[Job], Timeline.Remainder)] =
    if !query.show.kinds.contains(Timeline.Kind.Job) || query.goal.nonEmpty then
      Right((Vector.empty, Timeline.Remainder.Exhausted))
    else
      for
        anchor <- query.before.fold[Either[Problems, Option[Timeline.Anchor[Job]]]](Right(None))(cursor =>
          cursor.anchor[Job](Timeline.Kind.Job).map(Some(_)).toRight(NonEmptyVector.one(Refused.UnreadableCursor))
        )
        found <- jobs.page(
          Job.Query(
            kind = None,
            stage = query.show.phase.map(stageOf),
            limit = Job.Limit.lift.carried(query.limit),
            before = anchor.map(found => Job.Cursor(created = Job.Time.lift.carried(found.at), id = found.id)),
            since = None,
            until = None,
            subject = None
          )
        )
      yield
        val kept = found.jobs.filter(job => query.since.forall(from => !older(job, from)))
        val remainder =
          if found.next.nonEmpty && kept.size == found.jobs.size then Timeline.Remainder.Possible
          else Timeline.Remainder.Exhausted
        (kept, remainder)

  @tailrec
  private def failedJobs(
      since: Timeline.At,
      before: Option[Job.Cursor],
      gathered: Vector[Job]
  ): Either[Problems, Vector[Job]] =
    jobs.page(
      Job.Query(
        kind = None,
        stage = Some(Stage.Failed),
        limit = Job.Limit.lift.carried(limits.most),
        before = before,
        since = None,
        until = None,
        subject = None
      )
    ) match
      case Left(problems) => Left(problems)
      case Right(found)   =>
        val recent = found.jobs.takeWhile(job => !older(job, since))
        if recent.size < found.jobs.size || found.next.isEmpty then Right(gathered ++ recent)
        else failedJobs(since, found.next, gathered ++ recent)

object ActivityControllers:
  enum Refused extends KernelProblem derives CanEqual:
    case UnknownShow(asked: ActivityPage.Show)
    case UnreadableSince(asked: ActivityPage.Since)
    case UnreadableCursor
    def outcome: Outcome = Outcome.Usage

  def wire(problem: Refused): WireProblem =
    val (kind, text) = problem match
      case Refused.UnknownShow(asked) =>
        ("UnknownShow", s"unknown activity view: ${asked.shown}; one of all, running, agents, jobs, yours, problems")
      case Refused.UnreadableSince(asked) =>
        ("UnreadableSince", s"since takes a date, an ISO instant or 7d / 12h / 30m ago, not ${asked.shown}")
      case Refused.UnreadableCursor =>
        ("UnreadableCursor", "before takes the cursor a page of activity gave, unchanged")
    WireProblem(
      WireProblem.Group("activity"),
      WireProblem.Case.lift.carried(Words.of(kind)),
      WireProblem.Text.lift.carried(Words.of(text))
    )

  def query(asked: ActivityPage.Asked, limits: Timeline.Limits, now: Timeline.At): Either[Problems, Timeline.Query] =
    for
      show <- asked.show.fold[Either[Problems, Timeline.Show]](Right(Timeline.Show.Everything))(wire =>
        Timeline.Show
          .parsed(Timeline.Show.Wire.lift.carried(wire))
          .toRight(NonEmptyVector.one(Refused.UnknownShow(wire)))
      )
      since <- asked.since.fold[Either[Problems, Option[Timeline.At]]](Right(None))(wire =>
        Timeline.Since
          .bound(Timeline.Since.lift.carried(wire), now)
          .toRight(NonEmptyVector.one(Refused.UnreadableSince(wire)))
      )
      before <- asked.before.fold[Either[Problems, Option[Timeline.Cursor]]](Right(None))(wire =>
        Timeline.Cursor.Text.lift.carried(wire).read.toRight(NonEmptyVector.one(Refused.UnreadableCursor))
      )
    yield Timeline.Query(
      show = show,
      since = since,
      goal = asked.goal.flatMap(wire => Goal.Slug.stated(Goal.Slug.lift.carried(wire))),
      limit = limits.clamped(asked.limit.map(Timeline.Limit.lift.carried(_))),
      before = before
    )

  private type Words = Words.T
  private object Words extends Newtype[String, Pure]:
    private[ActivityControllers] def of(raw: String): Words = carry(raw)

  private def stageOf(phase: Timeline.Phase): Stage = phase match
    case Timeline.Phase.Running => Stage.Running
    case Timeline.Phase.Failed  => Stage.Failed
    case Timeline.Phase.Quiet   => Stage.Done

  private def phaseOf(stage: Stage): Timeline.Phase = stage match
    case Stage.Running                                              => Timeline.Phase.Running
    case Stage.Failed                                               => Timeline.Phase.Failed
    case Stage.Queued | Stage.Paused | Stage.Done | Stage.Cancelled => Timeline.Phase.Quiet

  private def stageWord(stage: Stage): Wire.State = stage match
    case Stage.Queued    => Wire.State("queued")
    case Stage.Running   => Wire.State("running")
    case Stage.Paused    => Wire.State("paused")
    case Stage.Done      => Wire.State("done")
    case Stage.Failed    => Wire.State("failed")
    case Stage.Cancelled => Wire.State("cancelled")

  private def older(job: Job, than: Timeline.At): Boolean =
    Ordering[Timeline.At].lt(Timeline.At.lift.carried(job.created), than)

  private def ended(stage: Stage): Boolean = stage match
    case Stage.Done | Stage.Failed | Stage.Cancelled => true
    case Stage.Queued | Stage.Running | Stage.Paused => false

  private def phaseOf(state: RunState): Timeline.Phase = state match
    case RunState.Running => Timeline.Phase.Running
    case RunState.Failed  => Timeline.Phase.Failed
    case RunState.Queued | RunState.Paused | RunState.Waiting | RunState.Done | RunState.Cancelled =>
      Timeline.Phase.Quiet

  private def settled(state: RunState): Boolean = state match
    case RunState.Done | RunState.Failed | RunState.Cancelled                    => true
    case RunState.Queued | RunState.Running | RunState.Paused | RunState.Waiting => false

  private def targetOf(row: RunJobs.Row, kind: RunJobs.TargetKind): Option[RunJobs.Target] =
    Option.when(row.specification.targetKind.contains(kind))(row.target)

  private def goalOf(row: RunJobs.Row): Option[Goal.Slug] =
    row.specification.goal
      .map(goal => Goal.Slug.lift.carried(goal))
      .orElse(targetOf(row, RunJobs.TargetKind("goal")).map(target => Goal.Slug.lift.carried(target)))

  private def run(record: RunService.Record): Timeline.Entry[Wire] =
    val row = record.row
    val id = Words.of(row.id.shown)
    val key = Timeline.Key.of(Timeline.Kind.Run, Timeline.Name.lift.carried(id))
    val goal = goalOf(row)
    val spec = row.specification
    Timeline.Entry(
      key = key,
      kind = Timeline.Kind.Run,
      at = Timeline.At.lift.carried(row.created),
      phase = phaseOf(record.state),
      goal = goal,
      writer = None,
      shown = Wire(
        key = Wire.Key.lift.carried(key),
        kind = Wire.Kind.Run,
        at = ActivityPage.At.lift.carried(row.created),
        state = Some(Wire.State.lift.carried(record.state.wire)),
        what = Some(Wire.What.lift.carried(row.pipeline)),
        text = row.observed.progress.map(Wire.Text.lift.carried(_)),
        error = row.observed.error.map(Wire.Text.lift.carried(_)),
        endedAt = Option.when(settled(record.state))(ActivityPage.At.lift.carried(row.updated)),
        goal = goal.map(ActivityPage.Goal.lift.carried(_)),
        job = Some(Wire.Job.lift.carried(id)),
        by = None,
        citekey = spec.citekey
          .map(Wire.Citekey.lift.carried(_))
          .orElse(targetOf(row, RunJobs.TargetKind("source")).map(Wire.Citekey.lift.carried(_))),
        article = targetOf(row, RunJobs.TargetKind("article")).map(Wire.Article.lift.carried(_)),
        queueItem = spec.acquireItem.map(Wire.QueueItem.lift.carried(_)),
        queueList = spec.acquireItem.map(_ => Wire.QueueList("acquire")),
        approval = None,
        target = Some(Wire.Target.lift.carried(row.target)),
        targetKind = spec.targetKind.map(Wire.TargetKind.lift.carried(_))
      )
    )

  private def job(found: Job): Timeline.Entry[Wire] =
    val id = Words.of(found.id.shown)
    val key = Timeline.Key.of(Timeline.Kind.Job, Timeline.Name.lift.carried(id))
    Timeline.Entry(
      key = key,
      kind = Timeline.Kind.Job,
      at = Timeline.At.lift.carried(found.created),
      phase = phaseOf(found.stage),
      goal = None,
      writer = None,
      shown = Wire(
        key = Wire.Key.lift.carried(key),
        kind = Wire.Kind.Job,
        at = ActivityPage.At.lift.carried(found.created),
        state = Some(stageWord(found.stage)),
        what = Some(Wire.What.lift.carried(found.kind)),
        text = found.progress.map(Wire.Text.lift.carried(_)),
        error = found.problems.map(problems => Wire.Text.lift.carried(problems.head.text)),
        endedAt = Option.when(ended(found.stage))(ActivityPage.At.lift.carried(found.updated)),
        goal = None,
        job = Some(Wire.Job.lift.carried(id)),
        by = None,
        citekey = None,
        article = None,
        queueItem = None,
        queueList = None,
        approval = None,
        target = None,
        targetKind = None
      )
    )

  private def log(item: QueueItem, runIds: Set[Words]): Timeline.Entry[Wire] =
    val key = Timeline.Key.of(Timeline.Kind.Log, Timeline.Name.lift.carried(QueueItem.Id.written(item.id)))
    val writer = item.createdJob.map(created =>
      if runIds.contains(Words.lift.carried(created)) then Timeline.Writer.Agent else Timeline.Writer.Job
    )
    Timeline.Entry(
      key = key,
      kind = Timeline.Kind.Log,
      at = Timeline.At.lift.carried(item.createdAt),
      phase = Timeline.Phase.Quiet,
      goal = item.goal,
      writer = writer,
      shown = Wire(
        key = Wire.Key.lift.carried(key),
        kind = Wire.Kind.Log,
        at = ActivityPage.At.lift.carried(item.createdAt),
        state = None,
        what = item.topic.map(Wire.What.lift.carried(_)),
        text = Some(Wire.Text.lift.carried(item.text)),
        error = None,
        endedAt = None,
        goal = item.goal.map(ActivityPage.Goal.lift.carried(_)),
        job = item.createdJob.map(Wire.Job.lift.carried(_)),
        by = writer.map(found => Wire.Writer.lift.carried(found.wire)),
        citekey = None,
        article = None,
        queueItem = Some(Wire.QueueItem.lift.carried(item.id)),
        queueList = Some(Wire.QueueList("log")),
        approval = None,
        target = None,
        targetKind = None
      )
    )

  private def person(record: ApprovalService.Record): Boolean =
    record.decided.nonEmpty && ApprovalService.Decider.of(record.outline).contains(ApprovalService.Decider.Person)

  private def articleKinds: Set[Approval.Kind] = Set(Approval.Kind("article-publish"), Approval.Kind("article-filter"))

  private def decision(record: ApprovalService.Record, runGoals: Map[Words, Goal.Slug]): Timeline.Entry[Wire] =
    val key = Timeline.Key.of(Timeline.Kind.Decision, Timeline.Name.lift.carried(Words.of(record.id.shown)))
    val proposed = record.proposed
    val run = proposed.run.map(found => Words.lift.carried(found))
    val goal = run
      .flatMap(runGoals.get)
      .orElse(
        Option.when(proposed.kind == Approval.Kind("goal-plan"))(Goal.Slug.lift.carried(proposed.subject))
      )
    val decided = record.decided.getOrElse(record.created)
    Timeline.Entry(
      key = key,
      kind = Timeline.Kind.Decision,
      at = Timeline.At.lift.carried(decided),
      phase = Timeline.Phase.Quiet,
      goal = goal,
      writer = None,
      shown = Wire(
        key = Wire.Key.lift.carried(key),
        kind = Wire.Kind.Decision,
        at = ActivityPage.At.lift.carried(decided),
        state = Some(Wire.State.lift.carried(record.state.wire)),
        what = Some(Wire.What.lift.carried(proposed.kind)),
        text = Some(Wire.Text.lift.carried(proposed.subject)),
        error = None,
        endedAt = None,
        goal = goal.map(ActivityPage.Goal.lift.carried(_)),
        job = run.map(Wire.Job.lift.carried(_)),
        by = None,
        citekey = proposed.details.citekey.map(Wire.Citekey.lift.carried(_)),
        article = Option.when(articleKinds.contains(proposed.kind))(Wire.Article.lift.carried(proposed.subject)),
        queueItem = None,
        queueList = None,
        approval = Some(Wire.Approval.lift.carried(record.id)),
        target = proposed.details.target.map(Wire.Target.lift.carried(_)),
        targetKind = None
      )
    )
