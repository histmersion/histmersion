package com.histmersion
package server

import api.automation.activity.ActivityPage
import domain.automation.activity.{ActivityControllers, Timeline}
import domain.automation.agents.RunService
import domain.automation.approvals.{ApprovalService, DecisionPolicy}
import domain.automation.subjects.{AgentRun, Approval, Goal, Subject}
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.{Granted, Permission}
import domain.kernel.principal.Principal
import domain.kernel.problem.{Outcome, Problems}
import kernel.Newtype
import util.data.exchange.Bundle
import util.jobs.{Job, JobService, RunJobs}
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.Instant
import java.util.UUID

import scala.annotation.tailrec

abstract class ActivityContract extends FunSuite:
  import ActivityContract.*

  protected def withWorld[A](use: World => A): A

  private given Creator = creator
  private inline given read: Granted.ResearchRead = Granted.ResearchRead(Principal.Local)
  private inline given write: Granted[Permission.ResearchWrite] = Granted.ResearchWrite(Principal.Local)

  private def ok[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)

  private def seeded(world: World): Seeded =
    val start = world.clock.instant()
    val busy = ok(world.jobs.create(Job.Kind("ingest"), creator, None))
    val _ = ok(world.jobs.transition(busy.id, expected = Stage.Queued, to = Stage.Running))
    val broken = ok(world.jobs.create(Job.Kind("events-import"), creator, None))
    val _ = ok(world.jobs.transition(broken.id, expected = Stage.Queued, to = Stage.Running))
    val _ = ok(
      world.jobs.failed(
        broken.id,
        Job.Progress("stopped"),
        NonEmptyVector.one(Job.Entry(Job.Entry.Group("Job"), Job.Entry.Case("Broken"), Job.Entry.Text("broke")))
      )
    )
    world.clock.advance(60)
    val second = world.clock.instant()
    val _ = ok(world.runJobs.insert(row(going, RunJobs.Status("running"), second, Some(RunJobs.Goal("rome")))))
    val _ = ok(world.runJobs.insert(row(stopped, RunJobs.Status("failed"), second, None)))
    world.clock.advance(60)
    val third = world.clock.instant()
    val byAgent = ok(
      world.queues.addition(note(QueueItem.Text("enriched"), third, Some(Goal.Slug("rome")), Some(text(going))))
    )
    val byJob = ok(world.queues.addition(note(QueueItem.Text("ingested"), third, None, Some(text(busy.id)))))
    val _ = ok(
      world.queues.addition(
        note(QueueItem.Text("pinned"), third, None, None).modify(_.status).setTo(QueueItem.Status.Note)
      )
    )
    world.clock.advance(60)
    val opened = ok(world.approvals.open(proposal(Some(AgentRun.Id.lift.carried(Words.of(text(going)))))))
    val mine = ok(world.approvals.decide(opened.id, ApprovalService.Decision.Approve, None)(effects))
    val _ = ok(world.approvals.propose(proposal(None), automatic)(effects))
    val _ = ok(world.approvals.open(proposal(None)))
    world.clock.advance(60)
    Seeded(
      busy = "job:" + text(busy.id),
      broken = "job:" + text(broken.id),
      going = "run:" + text(going),
      stopped = "run:" + text(stopped),
      byAgent = "log:" + QueueItem.Id.written(byAgent.id).toString,
      byJob = "log:" + QueueItem.Id.written(byJob.id).toString,
      decided = "decision:" + mine.id.toString,
      times = Vector(start, second, third)
    )

  private def asked(
      show: Option[String] = None,
      since: Option[String] = None,
      goal: Option[String] = None,
      limit: Option[Int] = None,
      before: Option[ActivityPage.Cursor] = None
  ): ActivityPage.Asked =
    ActivityPage.Asked(
      show = show.map(value => ActivityPage.Show.lift.carried(Words.of(value))),
      since = since.map(value => ActivityPage.Since.lift.carried(Words.of(value))),
      goal = goal.map(value => ActivityPage.Goal.lift.carried(Words.of(value))),
      limit = limit.map(value => ActivityPage.Limit.lift.carried(Counted.of(value))),
      before = before
    )

  private def keys(page: ActivityPage): Vector[String] = page.entries.map(entry => entry.key.toString)

  @tailrec
  private def walked(
      world: World,
      limit: Int,
      before: Option[ActivityPage.Cursor],
      gathered: Vector[String]
  ): Vector[String] =
    val page = ok(controllers(world).page(asked(limit = Some(limit), before = before)))
    assert(page.entries.size <= limit, page.toString)
    page.next match
      case None       => gathered ++ keys(page)
      case Some(next) => walked(world, limit, Some(next), gathered ++ keys(page))

  test("the activity merges runs, jobs, worklog notes and a person's decisions, newest first, key descending on ties"):
    withWorld { world =>
      val seed = seeded(world)
      val page = ok(controllers(world).page(asked()))
      val expected = Vector(seed.decided) ++ Vector(seed.byAgent, seed.byJob).sorted.reverse ++
        Vector(seed.going, seed.stopped).sorted.reverse ++ Vector(seed.busy, seed.broken).sorted.reverse
      assertEquals(keys(page), expected)
      assertEquals(page.next, None)
    }

  test("pages of every size join into the whole list: no entry lost or repeated across ties and sources"):
    withWorld { world =>
      val _ = seeded(world)
      val whole = keys(ok(controllers(world).page(asked())))
      (1 to whole.size + 1).foreach(limit =>
        assertEquals(walked(world, limit, None, Vector.empty), whole, s"limit $limit")
      )
    }

  test("each view keeps its kinds: running, agents, jobs, yours and problems"):
    withWorld { world =>
      val seed = seeded(world)
      def shown(view: String): Set[String] = keys(ok(controllers(world).page(asked(show = Some(view))))).toSet
      assertEquals(shown("running"), Set(seed.busy, seed.going))
      assertEquals(shown("problems"), Set(seed.broken, seed.stopped))
      assertEquals(shown("agents"), Set(seed.going, seed.stopped, seed.byAgent))
      assertEquals(shown("jobs"), Set(seed.busy, seed.broken, seed.byJob))
      assertEquals(shown("yours"), Set(seed.decided))
      assertEquals(shown(" ALL "), keys(ok(controllers(world).page(asked()))).toSet)
    }

  test("a goal keeps its runs, the notes filed under it and the decisions of its runs; since cuts older entries"):
    withWorld { world =>
      val seed = seeded(world)
      assertEquals(
        keys(ok(controllers(world).page(asked(goal = Some("rome"))))).toSet,
        Set(seed.going, seed.byAgent, seed.decided)
      )
      assertEquals(
        keys(ok(controllers(world).page(asked(since = Some(seed.times(2).toString))))).toSet,
        Set(seed.byAgent, seed.byJob, seed.decided)
      )
      assertEquals(keys(ok(controllers(world).page(asked(since = Some("1h"))))).size, 7)
    }

  test("entries carry what the list shows: state, pipeline, writer, goal and the approval"):
    withWorld { world =>
      val seed = seeded(world)
      val entries = ok(controllers(world).page(asked())).entries.map(entry => entry.key.toString -> entry).toMap
      val run = entries(seed.going)
      assertEquals(run.kind, ActivityPage.Entry.Kind.Run)
      assertEquals(run.state.map(_.toString), Some("running"))
      assertEquals(run.what.map(_.toString), Some("enrich-source"))
      assertEquals(run.goal.map(_.toString), Some("rome"))
      assertEquals(run.endedAt, None)
      assertEquals(entries(seed.stopped).endedAt.nonEmpty, true)
      assertEquals(entries(seed.byAgent).by.map(_.toString), Some("agent"))
      assertEquals(entries(seed.byJob).by.map(_.toString), Some("job"))
      assertEquals(entries(seed.broken).error.map(_.toString), Some("broke"))
      assertEquals(entries(seed.decided).approval.nonEmpty, true)
      assertEquals(entries(seed.decided).goal.map(_.toString), Some("rome"))
    }

  test("the counts are the runs and jobs running now and those failed in the last seven days"):
    withWorld { world =>
      val _ = seeded(world)
      val counts = ok(controllers(world).page(asked(show = Some("yours")))).counts
      assertEquals(counts.running.toString, "2")
      assertEquals(counts.problemsWeek.toString, "2")
    }

  test("an unknown view, an unreadable since and a cursor no page gave are usage problems"):
    withWorld { world =>
      val activity = controllers(world)
      def refused(request: ActivityPage.Asked): Outcome =
        activity.page(request).fold(problems => problems.head.outcome, page => fail(page.toString))
      assertEquals(refused(asked(show = Some("everything else"))), Outcome.Usage)
      assertEquals(refused(asked(since = Some("soon"))), Outcome.Usage)
      assertEquals(refused(asked(before = Some(ActivityPage.Cursor("nonsense")))), Outcome.Usage)
    }

object ActivityContract:
  final case class World(
      jobs: JobService,
      runJobs: RunJobs,
      runs: RunService,
      queues: QueueService,
      approvals: ApprovalService,
      clock: LeaseServiceContract.Moving
  )

  final case class Seeded(
      busy: String,
      broken: String,
      going: String,
      stopped: String,
      byAgent: String,
      byJob: String,
      decided: String,
      times: Vector[Instant]
  )

  def creator: Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Internal))

  def controllers(world: World): ActivityControllers =
    ActivityControllers(
      world.jobs,
      Some(world.runs),
      world.queues,
      world.approvals,
      Timeline.Limits(standard = Timeline.Limit(30), most = Timeline.Limit(500)),
      world.clock
    )

  def going: Id[RunJobs.Row] = Id.of[RunJobs.Row](UUID.fromString("01900000-0000-7000-8000-000000000001"))
  def stopped: Id[RunJobs.Row] = Id.of[RunJobs.Row](UUID.fromString("01900000-0000-7000-8000-000000000002"))

  private def text[E](id: Id[E]): String = id.toString

  def row(id: Id[RunJobs.Row], status: RunJobs.Status, at: Instant, goal: Option[RunJobs.Goal]): RunJobs.Row =
    RunJobs.Row(
      id = id,
      status = status,
      pipeline = RunJobs.Pipeline("enrich-source"),
      target = RunJobs.Target("smith2020"),
      params = RunJobs.Document("{}"),
      dry = RunJobs.Dry.No,
      creator = creator,
      created = RunJobs.Stamp.lift.carried(Moment.of(at)),
      updated = RunJobs.Stamp.lift.carried(Moment.of(at)),
      specification = RunJobs.Specification.empty.modify(_.goal).setTo(goal)
    )

  def note(text: QueueItem.Text, at: Instant, goal: Option[Goal.Slug], job: Option[String]): QueueItem.Addition =
    QueueItem.Addition(
      list = QueueItem.List.Log,
      text = text,
      topic = None,
      status = QueueItem.Status.Open,
      reason = None,
      createdAt = Some(Bundle.Time.lift.carried(Moment.of(at))),
      goal = goal,
      job = job.map(value => QueueItem.Job.lift.carried(Words.of(value)))
    )

  def proposal(run: Option[AgentRun.Id]): ApprovalService.Proposed =
    ApprovalService.Proposed(
      Approval.Kind("article-filter"),
      Subject("article"),
      run,
      None,
      ApprovalService.Payload("{}")
    )

  def automatic: DecisionPolicy =
    DecisionPolicy(
      automatic = Set(Approval.Kind("article-filter")),
      held = Set.empty,
      authority = Set(Approval.Kind("article-filter")),
      autoWait = None
    )

  def effects: ApprovalService.Effects = new ApprovalService.Effects:
    def validate(record: ApprovalService.Record): Either[Problems, Unit] = Right(())
    def apply(
        record: ApprovalService.Record
    )(using Granted[Permission.ResearchWrite], Creator): Either[Problems, ApprovalService.Result] =
      Right(ApprovalService.Result("applied"))
    def failed(problems: Problems): ApprovalService.Result = ApprovalService.Result("refused")

  private object Moment extends Newtype[Instant, Pure]:
    def of(value: Instant): T = carry(value)

  private object Words extends Newtype[String, Pure]:
    def of(value: String): T = carry(value)

  private object Counted extends Newtype[Int, Pure]:
    def of(value: Int): T = carry(value)
