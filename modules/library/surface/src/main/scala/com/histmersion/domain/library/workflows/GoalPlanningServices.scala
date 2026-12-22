package com.histmersion
package domain.library.workflows

import domain.automation.agents.{Checkpoint, RunApprovals, RunService, RunSteps}
import domain.automation.approvals.ApprovalService
import domain.automation.goals.{GoalPlanning, GoalPlanService, GoalRecordService, GoalService, GoalsFile}
import domain.automation.subjects.{AgentRun, Approval, Goal, OpenWork}
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.paging.Paging
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.search.{Facet, Filter, SearchService}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.jobs.RunJobs

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock

final class GoalPlanningServices(
    goals: GoalService,
    plans: GoalPlanService,
    titles: GoalsFile.Titles,
    search: SearchService,
    proposals: ApprovalService.Proposals,
    queues: QueueService,
    authorizer: Authorizer,
    clock: Clock
) extends GoalPlanning.Owner:
  import GoalPlanningServices.*

  def load(record: RunService.Record): Either[Problems, GoalPlanning.Loaded] = authorizer
    .lend(
      Grant.ResearchRead,
      principal(record)
    ) {
      for
        state <- goals.snapshot
        goal <- GoalRecordService.located(state, Goal.Slug.lift.carried(record.row.target))
        named <- GoalsFile.titled(state, titles)
        topics <- vocabulary(record, Facet.Field.Topics)
        tags <- vocabulary(record, Facet.Field.Tags)
      yield GoalPlanning.Loaded(
        slug = goal.goal.slug,
        title = goal.goal.title,
        notes = goal.notes,
        tags = goal.tags,
        regions = goal.regions,
        periodStart = goal.period.flatMap(_.start),
        periodEnd = goal.period.flatMap(_.end),
        children = state.goals
          .filter(_.parentUid.contains(goal.mark.uid))
          .sortBy(_.goal.slug)(using Goal.Slug.listed)
          .map(child => Text.words(s"${child.goal.slug.shown} — ${child.goal.title.shown}")),
        queries = goal.links.filter(_.kind == Goal.Link.Kind.Query).map(link => OpenWork.Text.lift.carried(link.ref)),
        linked = goal.links
          .filter(link => link.kind == Goal.Link.Kind.Source || link.kind == Goal.Link.Kind.Article)
          .map(link =>
            Text.words(
              s"${link.kind.wire.shown} [[${link.ref.shown}]]${named.get(link.kind).flatMap(_.get(link.ref)).fold("")(title => s" — ${title.shown}")}"
            )
          ),
        topics = topics,
        tags0 = tags
      )
    }
    .flatten

  private def vocabulary(record: RunService.Record, field: Facet.Field): Either[Problems, Vector[OpenWork.Text]] =
    authorizer
      .lend(Grant.LibraryRead, principal(record)) {
        search
          .facets(Facet.Asked(field, None, Filter.everything, Paging.Size(40)))
          .map(_.map(row => OpenWork.Text.lift.carried(row.value)))
      }
      .flatten

  def approval(record: RunService.Record, plan: OpenWork.Plan): ApprovalService.Proposed = ApprovalService.Proposed(
    kind = Approval.Kind("goal-plan"),
    subject = plan.goal,
    run = Some(Text.run(record)),
    seq = None,
    payload = proposals.plan(plan)
  )

  def empty(
      record: RunService.Record,
      plan: OpenWork.Plan,
      writes: RunSteps.Writes,
      observations: RunSteps.Observations
  )(using Creator): Either[Problems, RunJobs.Progress] =
    logged(
      record,
      Text.progress(
        s"plan-goal ${plan.goal.shown}: nothing survived the checks (${plan.dropped.size} dropped); no approval was opened (agent run ${record.row.id.shown.take(8)})"
      ),
      writes,
      observations
    )

  def apply(
      record: RunService.Record,
      plan: OpenWork.Plan,
      decision: RunApprovals.Decided,
      writes: RunSteps.Writes,
      observations: RunSteps.Observations
  )(using Creator): Either[Problems, GoalPlanning.Applied] =
    for
      applied <-
        if decision.approved != RunApprovals.Approved.yes then Right(GoalPlanService.Applied.empty)
        else
          writes.write(Checkpoint.Output.lift.carried(proposals.plan(plan)))(
            authorizer.lend(Grant.ResearchWrite, principal(record))(plans(Text.run(record), plan, decision)).flatten
          )(GoalPlanService.Applied.empty)
      _ <- applied.skipped.foldLeft[Either[Problems, Unit]](Right(())) { (before, slug) =>
        before.flatMap(_ =>
          observations.warning(Text.warning(s"apply: '${slug.shown}' became a goal meanwhile; left as it is"))
        )
      }
      line <- logged(
        record,
        if decision.approved != RunApprovals.Approved.yes then
          Text.progress(
            s"plan-goal ${plan.goal.shown}: the plan was rejected; nothing was created (agent run ${record.row.id.shown.take(8)})"
          )
        else if record.row.dry == RunJobs.Dry.Yes then
          Text.progress(
            s"plan-goal ${plan.goal.shown}: plan not applied (dry run: not written) (agent run ${record.row.id.shown.take(8)})"
          )
        else
          Text.progress(
            s"plan-goal ${plan.goal.shown}: approved — ${applied.created.shown} sub-goal(s), ${plan.queries.size} query link(s), ${applied.linked.shown} work(s) in the corpus linked, ${applied.queued.shown} queued for acquisition (agent run ${record.row.id.shown.take(8)})"
          )
        ,
        writes,
        observations
      )
    yield GoalPlanning.Applied(line, created = applied.created, linked = applied.linked, queued = applied.queued)

  private def logged(
      record: RunService.Record,
      line: RunJobs.Progress,
      writes: RunSteps.Writes,
      observations: RunSteps.Observations
  )(using Creator): Either[Problems, RunJobs.Progress] =
    for
      _ <- writes.write(Text.document(line))(
        queues
          .addition(
            QueueItem.Addition(
              list = QueueItem.List.Log,
              text = QueueItem.Text.lift.carried(line),
              topic = Some(QueueItem.Topic.day(clock)),
              status = QueueItem.Status.Open,
              reason = None,
              createdAt = None,
              goal = Some(Goal.Slug.lift.carried(record.row.target)),
              job = Some(QueueItem.Job.lift.carried(Text.run(record)))
            )
          )
          .map(_ => ())
      )(())
      _ <- observations.finished(line, None)
    yield line

  private def principal(record: RunService.Record): Principal = record.row.starter.getOrElse(Principal.Anonymous)

object GoalPlanningServices:
  private object Text extends Newtype[String, Pure]:
    private[GoalPlanningServices] def words(value: String): OpenWork.Text = OpenWork.Text.lift.carried(carry(value))
    private[GoalPlanningServices] def progress(value: String): RunJobs.Progress =
      RunJobs.Progress.lift.carried(carry(value))
    private[GoalPlanningServices] def warning(value: String): RunJobs.Warning =
      RunJobs.Warning.lift.carried(carry(value))
    def run(record: RunService.Record): AgentRun.Id = AgentRun.Id.lift.carried(carry(record.row.id.shown))
    def document(line: RunJobs.Progress): Checkpoint.Output =
      Checkpoint.Output.lift.carried(carry(writeToString(unwrap(lift.carried(line)))))
