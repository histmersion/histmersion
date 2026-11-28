package com.histmersion
package domain

import com.histmersion.util.json.JsonCodec.given
import com.histmersion.domain.automation.agents.Checkpointed
import com.histmersion.domain.library.workflows.TwinTransformers
import com.histmersion.api.research.workflows as wire

object KernelTransformers extends TwinTransformers:
  given proposal: Checkpointed[Proposal] = stored[Proposal, wire.Proposal]
