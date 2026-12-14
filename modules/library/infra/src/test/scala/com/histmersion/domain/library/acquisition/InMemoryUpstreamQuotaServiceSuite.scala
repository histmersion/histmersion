package com.histmersion
package domain.library.acquisition

import util.database.SharedState

import java.time.Clock

final class InMemoryUpstreamQuotaServiceSuite extends UpstreamQuotaServiceContract:
  protected def withServices[A](clock: Clock)(use: (() => UpstreamQuotaService) => A): A =
    val state = SharedState(Option.empty[CoreQuota.State])
    use(() => UpstreamQuotaService.InMemory(state, clock))
