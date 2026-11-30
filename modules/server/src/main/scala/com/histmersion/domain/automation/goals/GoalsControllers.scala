package com.histmersion
package domain.automation.goals
import com.histmersion.util.json.RawJson.*
import com.histmersion.util.json.RawJson
import com.histmersion.util.problem.{Legacy, Problem}

import com.histmersion.api.exchange.Bundle

import com.histmersion.api.Api
import com.histmersion.api.automation.{Goal, GoalsExport, ItemStatus}
import com.histmersion.api.Write
import com.histmersion.api.aliases.LabelRename
import com.histmersion.api.automation.Goal.Plans.{GoalLink, GoalView, LinkKind, Plan}
import com.histmersion.domain.automation.worklists.{QueueItemId, QueueService}
import com.histmersion.util.data.maintenance.WriteGate
import com.histmersion.api.aliases.LabelRenamed
import com.histmersion.domain.Creator
import com.histmersion.domain.KernelTransformers.given
import com.histmersion.domain.automation.Goal as DomainGoal
import io.scalaland.chimney.dsl.*
import com.histmersion.lint.{tolerated, LintRule}

/** The goals' operations as REST, MCP and the CLI reach them: list, read, put, patch, delete and rename a goal, and the
  * `meta/GOALS.md` export. An old slug (V053) answers as the goal it was renamed to, and a write to one goes there
  * (#1799); every write holds the maintenance guard.
  */
final class GoalsControllers(
    goals: GoalService,
    queues: QueueService,
    current: domain.automation.Goal.Slug => domain.automation.Goal.Slug,
    pageSize: Option[PageSize] => PageSize,
    maintenance: WriteGate
):
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  private def notFound(slug: domain.automation.Goal.Slug) =
    Api.Error(
      Problem.NotFound.Entity(Problem.TypeName.of(Goal.Slug), Problem.Raw(s"${slug.value}")),
      Some(Api.Error.Code(Write.CodeNotFound))
    )

  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  def list(q: Api.GoalQuery): Goal.List = goals
    .page(
      q.status.map(s => domain.automation.Goal.Status.Wire(s.value)),
      pageSize(q.limit.flatMap(l => PageSize.option(l.value))),
      q.offset.flatMap(o => Offset.option(o.value)).getOrElse(Offset(0))
    )
    .transformInto[Goal.List]

  def get(slug: domain.automation.Goal.Slug): Either[Api.Error, Goal] =
    goals.get(current(slug)).map(_.transformInto[Goal]).toRight(notFound(slug))

  /** A put replaces the goal. */
  def put(slug: domain.automation.Goal.Slug, in: Goal.Put)(using Creator.New): Either[Api.Error, Goal] =
    maintenance.guard(WriteGate.OperationName("put_goal")):
      val now = current(slug)
      goals.put(now, in.transformInto[DomainGoal.Put]).flatMap(_ => get(now))

  def patch(slug: domain.automation.Goal.Slug, p: Goal.Patch): Either[Api.Error, Goal] =
    maintenance.guard(WriteGate.OperationName("patch_goal")):
      val now = current(slug)
      goals.patch(now, p.transformInto[DomainGoal.Patch]).flatMap(_ => get(now))

  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  def delete(slug: domain.automation.Goal.Slug): Either[Api.Error, Goal.Deleted] =
    maintenance.guard(WriteGate.OperationName("delete_goal")):
      val now = current(slug)
      if goals.delete(now) then Right(Goal.Deleted(Goal.Slug(now.value), Goal.Deleted.Value.Deleted))
      else Left(notFound(slug))

  /** `POST /api/goals/{slug}/rename` — a new slug; the old one keeps resolving (V053). */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def rename(slug: domain.automation.Goal.Slug, req: LabelRename): Either[Api.Error, LabelRenamed] =
    maintenance.guard(WriteGate.OperationName("rename_goal")):
      val from = current(slug)
      for
        valid <- LabelRename.validate(
          Bundle.Kind.Goal,
          LabelRename.Label(from.value),
          LabelRename.Label(req.to.value)
        )
        to <- domain.automation.Goal.Slug
          .either(valid.value)
          .left
          .map(_ =>
            Api.Error(
              Problem.Unclassified(
                Legacy.Text(
                  s"'${valid.value}' is not a goal slug (lower-case letters, digits, '_', '.' and '-', at most 121 characters)"
                )
              ),
              Some(Api.Error.Code(Write.CodeInvalid))
            )
          )
        _ <- goals.rename(from, to)
      yield LabelRenamed(Bundle.Kind.Goal, LabelRenamed.From(from.value), LabelRenamed.To(to.value))

  /** `meta/GOALS.md`: every goal as its view (links, schedules, approved plan, run cap — the same parts
    * `GET /api/goals/{slug}/view` returns), plus the state of each linked work-list item so the file can show it done
    * or open. Read-only; the rendering is [[GoalsExport.render]].
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(
    LintRule.G44Conversion,
    "pending G44 (a controller hands the wire value to the domain's parse, not .value)"
  )
  def exportText(): String =
    val schedules = goals.schedules(None).groupBy(_.goal)
    val views = goals.all().map { g =>
      val wire = g.transformInto[Goal]
      val (plan, budget) = goals.planAndBudget(g.slug).getOrElse((None, None))
      GoalView(
        wire,
        Nil,
        goals.links(g.slug).map(_.transformInto[GoalLink]),
        schedules.getOrElse(wire.slug, Nil),
        plan.flatMap(j => RawJson.decode[Plan](j.value).toOption),
        budget.map(b => GoalView.BudgetUsd(b.toDouble))
      )
    }
    val itemIds = views.flatMap(_.links).filter(_.kind == LinkKind.QueueItem).flatMap(_.ref.value.toIntOption).distinct
    val status = queues
      .byIds(itemIds.map(QueueItemId(_)))
      .map(i => GoalLink.QueueNumber(i.id.value) -> ItemStatus.Wire(i.status.value))
      .toMap
    GoalsExport.render(views, status)
