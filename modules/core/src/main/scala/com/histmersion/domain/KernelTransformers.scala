package com.histmersion
package domain

import com.histmersion.util.json.JsonCodec
import com.histmersion.util.json.JsonCodec.given
import com.histmersion.domain.automation.Approval
import com.histmersion.domain.automation.agents.Checkpointed
import com.histmersion.domain.library.workflows.TwinTransformers
import com.histmersion.api.library.{Citekey, Edge, EdgesPatch, MetadataPatch, Source}
import com.histmersion.api.research.workflows as wire
import com.histmersion.api.automation.Goal as WireGoal
import com.histmersion.api.automation.Creation as WireCreation
import com.histmersion.api.RowCount
import com.histmersion.api.personal.UnreadPage
import io.scalaland.chimney.dsl.*
import io.scalaland.chimney.Transformer

object KernelTransformers extends TwinTransformers:
  given proposal: Checkpointed[Proposal] = stored[Proposal, wire.Proposal]

  given goalSlugIn: Transformer[WireGoal.Slug, automation.Goal.Slug] = automation.Goal.Slug.stored(_)
  given planIn: Transformer[WireGoal.Plans.Plan, PlanAnswer.Plan] = Transformer.derive
  given planOut: Transformer[PlanAnswer.Plan, WireGoal.Plans.Plan] = Transformer.derive
  given plan: Checkpointed[PlanAnswer.Plan] = stored[PlanAnswer.Plan, WireGoal.Plans.Plan]
  given goalStatusIn: Transformer[WireGoal.StatusValue, automation.Goal.Status.Wire] =
    automation.Goal.Status.Wire.stored(_)
  given goalStatusOut: Transformer[automation.Goal.Status.Wire, WireGoal.StatusValue] = WireGoal.StatusValue.stored(_)
  given creationIn: Transformer[WireCreation, Creator.Recorded] = Transformer.derive
  given creationOut: Transformer[Creator.Recorded, WireCreation] = Transformer.derive
  given goalOut: Transformer[automation.Goal, WireGoal] = Transformer.derive
  given goalsListed: Transformer[automation.Goal.Listed, WireGoal.List] = listed =>
    WireGoal.List.of(
      listed.total.transformInto[RowCount],
      listed.goals.map(_.transformInto[WireGoal]),
      listed.offset.transformInto[UnreadPage.Offset]
    )
  given goalLinkOut: Transformer[automation.Goal.Linked, WireGoal.Plans.GoalLink] = Transformer.derive
  given goalPutIn: Transformer[WireGoal.Put, automation.Goal.Put] = Transformer.derive
  given goalPatchIn: Transformer[WireGoal.Patch, automation.Goal.Patch] = Transformer.derive
  given proposedIn: Transformer[WireGoal.Plans.Proposed, PlanAnswer.Proposed] = Transformer.derive
  given proposedOut: Transformer[PlanAnswer.Proposed, WireGoal.Plans.Proposed] = Transformer.derive
  given proposed: Checkpointed[PlanAnswer.Proposed] = stored[PlanAnswer.Proposed, WireGoal.Plans.Proposed]

  val planAnswer: JsonCodec[PlanAnswer] = answer[PlanAnswer, WireGoal.Plans.Answer]

  extension (p: Proposal)
    def patch: Source.Patch = p.kind match
      case Approval.Kind.StatusChange =>
        Source.Patch(metadata = Some(MetadataPatch(status = p.status.map(_.transformInto[Source.Status]))))
      case Approval.Kind.Edge =>
        Source.Patch(edges =
          Some(
            EdgesPatch(add = (for k <- p.edgeKind; t <- p.target
            yield Edge.Input(t.transformInto[Citekey], k.transformInto[Edge.Kind])).toList)
          )
        )
      case _ => Source.Patch()
