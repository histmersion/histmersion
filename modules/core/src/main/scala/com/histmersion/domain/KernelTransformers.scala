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
import io.scalaland.chimney.dsl.*
import io.scalaland.chimney.Transformer

object KernelTransformers extends TwinTransformers:
  given proposal: Checkpointed[Proposal] = stored[Proposal, wire.Proposal]

  given goalSlugIn: Transformer[WireGoal.Slug, automation.Goal.Slug] = automation.Goal.Slug.stored(_)
  given planIn: Transformer[WireGoal.Plans.Plan, PlanAnswer.Plan] = Transformer.derive
  given planOut: Transformer[PlanAnswer.Plan, WireGoal.Plans.Plan] = Transformer.derive
  given plan: Checkpointed[PlanAnswer.Plan] = stored[PlanAnswer.Plan, WireGoal.Plans.Plan]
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
