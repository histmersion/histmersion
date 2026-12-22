package com.histmersion
package domain.automation.stored

import domain.automation.agents.{Checkpoint, RunApprovals, RunSteps}
import domain.automation.approvals.ApprovalService
import domain.automation.goals.{GoalPlanning, GoalPlanService, PlanGoal, StoredGoal}
import domain.automation.subjects.{Approval, Goal, OpenWork, Subject}
import domain.kernel.time.Year
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.jobs.RunJobs

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException, JsonValueCodec}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

private[automation] object GoalCheckpoints:
  def codecs: GoalPlanning.Codecs = Codecs()

  final private class Codecs extends GoalPlanning.Codecs:
    def answer: RunSteps.Codec[PlanGoal.Answer] = codec[Answer, PlanGoal.Answer](
      _.transformInto[PlanGoal.Answer],
      _.transformInto[Answer]
    )
    def loaded: RunSteps.Codec[GoalPlanning.Loaded] = codec[Loaded, GoalPlanning.Loaded](
      _.transformInto[GoalPlanning.Loaded],
      _.transformInto[Loaded]
    )
    def proposed: RunSteps.Codec[PlanGoal.Proposed] = codec[Proposed, PlanGoal.Proposed](
      _.transformInto[PlanGoal.Proposed],
      _.transformInto[Proposed]
    )
    def plan: RunSteps.Codec[OpenWork.Plan] = codec[WorkProposal.Plan, OpenWork.Plan](
      _.transformInto[OpenWork.Plan],
      _.transformInto[WorkProposal.Plan]
    )
    def decided: RunSteps.Codec[RunApprovals.Decided] = codec[Decided, RunApprovals.Decided](
      _.transformInto[RunApprovals.Decided],
      _.transformInto[Decided]
    )
    def applied: RunSteps.Codec[GoalPlanning.Applied] = codec[Applied, GoalPlanning.Applied](
      _.transformInto[GoalPlanning.Applied],
      _.transformInto[Applied]
    )
    def closed: RunSteps.Codec[RunJobs.Progress] = codec[RunJobs.Progress, RunJobs.Progress](identity, identity)

  final private case class Answer(
      rationale: OpenWork.Text,
      subGoals: Vector[WorkProposal.SubGoal],
      queries: Vector[OpenWork.Text],
      works: Vector[Work]
  ) derives KindlingsJsonValueCodec

  final private case class Work(doi: Subject, why: OpenWork.Text) derives KindlingsJsonValueCodec

  final private case class Loaded(
      slug: Goal.Slug,
      title: Goal.Title,
      notes: Option[StoredGoal.Notes],
      tags: Vector[StoredGoal.Tag],
      regions: Vector[StoredGoal.Region],
      periodStart: Option[Year],
      periodEnd: Option[Year],
      children: Vector[OpenWork.Text],
      queries: Vector[OpenWork.Text],
      linked: Vector[OpenWork.Text],
      topics: Vector[OpenWork.Text],
      tags0: Vector[OpenWork.Text]
  ) derives KindlingsJsonValueCodec

  final private case class Proposed(
      rationale: OpenWork.Text,
      subGoals: Vector[WorkProposal.SubGoal],
      queries: Vector[OpenWork.Text],
      works: Vector[Work],
      dropped: Vector[OpenWork.Text]
  ) derives KindlingsJsonValueCodec

  final private case class Decided(
      approved: RunApprovals.Approved,
      approval: Option[Approval.Id],
      note: Option[ApprovalService.Note]
  ) derives KindlingsJsonValueCodec

  final private case class Applied(
      line: RunJobs.Progress,
      created: GoalPlanService.Count,
      linked: GoalPlanService.Count,
      queued: GoalPlanService.Count
  ) derives KindlingsJsonValueCodec

  private def codec[S, A](decoded: S -> A, encoded: A -> S)(using JsonValueCodec[S]): RunSteps.Codec[A] =
    new RunSteps.Codec[A]:
      def read(output: Checkpoint.Output): Either[RunSteps.Feedback, A] =
        try
          readFromString[Option[S]](Text.raw(output))(using summon[KindlingsJsonValueCodec[Option[S]]])
            .toRight(RunSteps.Feedback("the checkpoint is not the step's stored shape"))
            .map(decoded)
        catch case _: JsonReaderException => Left(RunSteps.Feedback("the checkpoint is not the step's stored shape"))
      def write(value: A): Checkpoint.Output = Text.output(writeToString(encoded(value)))

  private object Text extends Newtype[String, Pure]:
    def raw(output: Checkpoint.Output): String = unwrap(lift.carried(output))
    def output(document: String): Checkpoint.Output = Checkpoint.Output.lift.carried(carry(document))
