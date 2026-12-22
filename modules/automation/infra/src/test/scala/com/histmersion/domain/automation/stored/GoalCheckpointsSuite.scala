package com.histmersion
package domain.automation.stored

import domain.automation.agents.{Checkpoint, RunApprovals, RunSteps}
import domain.automation.approvals.ApprovalService
import domain.automation.goals.{GoalPlanning, GoalPlanService, PlanGoal, StoredGoal}
import domain.automation.subjects.{Approval, Goal, OpenWork, Subject}
import domain.kernel.time.Year
import util.jobs.RunJobs

import munit.FunSuite

final class GoalCheckpointsSuite extends FunSuite:
  private val codecs = GoalCheckpoints.codecs
  private val child =
    OpenWork.SubGoal(Subject("zq-child"), OpenWork.Text("Question"), None, Vector(OpenWork.Text("evidence")))
  private val work = PlanGoal.Work(Subject("10.1234/verified"), OpenWork.Text("Check the dating"))
  private val answer =
    PlanGoal.Answer(OpenWork.Text("A plan"), Vector(child), Vector(OpenWork.Text("tin dating")), Vector(work))
  private val proposed = PlanGoal.Proposed(
    rationale = answer.rationale,
    subGoals = answer.subGoals,
    queries = answer.queries,
    works = answer.works,
    dropped = Vector(OpenWork.Text("not verified upstream"))
  )
  private val plan = OpenWork.Plan(
    goal = Subject("zq-goal"),
    rationale = answer.rationale,
    subGoals = answer.subGoals,
    queries = answer.queries,
    works = Vector(
      OpenWork.Work(
        work.doi,
        Some(OpenWork.Text("Tin")),
        Some(OpenWork.Number(2001)),
        Vector.empty,
        None,
        OpenWork.Flag(literal = false),
        OpenWork.Flag(literal = true),
        work.why
      )
    ),
    dropped = proposed.dropped
  )

  private def roundtrip[A](codec: RunSteps.Codec[A], value: A)(using CanEqual[A, A]): Unit =
    assertEquals(codec.read(codec.write(value)), Right(value))

  test("every goal workflow checkpoint round-trips through its owned stored row"):
    roundtrip(codecs.answer, answer)
    roundtrip(codecs.proposed, proposed)
    roundtrip(codecs.plan, plan)
    roundtrip(
      codecs.decided,
      RunApprovals.Decided(RunApprovals.Approved.yes, Some(Approval.Id(11L)), Some(ApprovalService.Note("checked")))
    )
    roundtrip(
      codecs.applied,
      GoalPlanning.Applied(
        RunJobs.Progress("applied"),
        created = GoalPlanService.Count(1),
        linked = GoalPlanService.Count(0),
        queued = GoalPlanService.Count(1)
      )
    )
    roundtrip(codecs.closed, RunJobs.Progress("nothing survived"))
    roundtrip(
      codecs.loaded,
      GoalPlanning.Loaded(
        slug = Goal.Slug("zq-goal"),
        title = Goal.Title("Question"),
        notes = Some(StoredGoal.Notes("Check the dating")),
        tags = Vector(StoredGoal.Tag("evidence")),
        regions = Vector(StoredGoal.Region("Synthetic region")),
        periodStart = Some(Year(-500L)),
        periodEnd = Some(Year(-400L)),
        children = Vector.empty,
        queries = answer.queries,
        linked = Vector(OpenWork.Text("source [[zq2001_tin]] — Tin")),
        topics = Vector(OpenWork.Text("history")),
        tags0 = Vector(OpenWork.Text("evidence"))
      )
    )

  test("null and malformed roots cannot stand for successful goal checkpoints"):
    val all: Vector[RunSteps.Codec[?]] =
      Vector(codecs.answer, codecs.loaded, codecs.proposed, codecs.plan, codecs.decided, codecs.applied, codecs.closed)
    all.foreach { codec =>
      assert(codec.read(Checkpoint.Output("null")).isLeft)
      assert(codec.read(Checkpoint.Output("{")).isLeft)
      assert(codec.read(Checkpoint.Output("{}")).isLeft)
    }

  test("retained approval decisions preserve the former dry-run zero identifier"):
    assertEquals(
      codecs.decided.read(Checkpoint.Output("""{"approved":true,"approval":0,"note":"dry run"}""")),
      Right(
        RunApprovals.Decided(RunApprovals.Approved.yes, Some(Approval.Id(0L)), Some(ApprovalService.Note("dry run")))
      )
    )
