package com.histmersion
package domain

import com.histmersion.util.json.JsonCodec.given
import com.histmersion.domain.automation.Approval
import com.histmersion.domain.automation.agents.Checkpointed
import com.histmersion.domain.library.workflows.TwinTransformers
import com.histmersion.api.library.{Citekey, Edge, EdgesPatch, MetadataPatch, Source}
import com.histmersion.api.research.workflows as wire
import io.scalaland.chimney.dsl.*

object KernelTransformers extends TwinTransformers:
  given proposal: Checkpointed[Proposal] = stored[Proposal, wire.Proposal]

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
