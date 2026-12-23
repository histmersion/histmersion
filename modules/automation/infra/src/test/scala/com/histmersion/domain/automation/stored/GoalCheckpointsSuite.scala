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

  test("master's goal-planning checkpoints read as their steps' values"):
    def read[A](codec: RunSteps.Codec[A], document: Checkpoint.Output): A =
      codec.read(document).fold(feedback => fail(feedback.toString), identity)
    val loaded = read(
      codecs.loaded,
      Checkpoint.Output(
        """{"children":[],"linked":[],"notes":"where the tin came from","periodEnd":null,"periodStart":null,"queries":[],"regions":[],"slug":"zq-goal","tags":[],"tags0":[],"title":"Zq tin in the Bronze Age","topics":["zq_tin"]}"""
      )
    )
    assertEquals(loaded.slug, Goal.Slug("zq-goal"))
    assertEquals(loaded.notes, Some(StoredGoal.Notes("where the tin came from")))
    assertEquals(loaded.topics, Vector(OpenWork.Text("zq_tin")))
    val proposedRow = read(
      codecs.proposed,
      Checkpoint.Output(
        """{"dropped":[],"queries":["Bronze Age tin isotopes"],"rationale":"tin sources and their dating","subGoals":[{"notes":"where it was mined","slug":"zq-tin-mines","tags":["tin"],"title":"Tin mines"}],"works":[{"doi":"10.5555/zq.in","why":"already read"},{"doi":"10.5555/zq.ghost","why":"invented"}]}"""
      )
    )
    assertEquals(proposedRow.subGoals.map(_.slug), Vector(Subject("zq-tin-mines")))
    assertEquals(proposedRow.works.map(_.doi), Vector(Subject("10.5555/zq.in"), Subject("10.5555/zq.ghost")))
    val verified = read(
      codecs.plan,
      Checkpoint.Output(
        """{"dropped":["10.5555/zq.ghost: not verified upstream"],"goal":"zq-goal","queries":["Bronze Age tin isotopes"],"rationale":"tin sources and their dating","subGoals":[{"notes":"where it was mined","slug":"zq-tin-mines","tags":["tin"],"title":"Tin mines"}],"works":[{"authors":[],"citekey":"zq2019_tin","doi":"10.5555/zq.in","inCorpus":true,"isOa":false,"title":"Bronze Age tin","why":"already read","year":2019},{"authors":["Berger"],"citekey":null,"doi":"10.5555/zq.out","inCorpus":false,"isOa":false,"title":"Zq tin isotopes","why":"the isotope study","year":2023}]}"""
      )
    )
    assertEquals(verified.goal, Subject("zq-goal"))
    assertEquals(verified.works.map(_.doi), Vector(Subject("10.5555/zq.in"), Subject("10.5555/zq.out")))
    assertEquals(verified.dropped.size, 1)
    assertEquals(codecs.plan.read(codecs.plan.write(verified)), Right(verified))
    assertEquals(
      read(codecs.decided, Checkpoint.Output("""{"approval":12,"approved":true,"note":"good plan"}""")),
      RunApprovals.Decided(RunApprovals.Approved.yes, Some(Approval.Id(12L)), Some(ApprovalService.Note("good plan")))
    )
    val applied = read(
      codecs.applied,
      Checkpoint.Output("""{"created":1,"line":"plan-goal zq-goal: approved — 1 sub-goal(s)","linked":1,"queued":1}""")
    )
    assertEquals(applied.created, GoalPlanService.Count(1))
    assertEquals(
      read(codecs.closed, Checkpoint.Output("\"plan-goal zq-goal: nothing survived the checks\"")),
      RunJobs.Progress("plan-goal zq-goal: nothing survived the checks")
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
