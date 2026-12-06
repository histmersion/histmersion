package com.histmersion.domain.library.acquisition

import java.time.Clock
import java.util.concurrent.atomic.AtomicReference

final class InMemoryUpstreamQuotaServiceSuite extends UpstreamQuotaServiceContract:
  protected def withServices[A](clock: Clock)(use: (() => UpstreamQuotaService) => A): A =
    val state = AtomicReference(Option.empty[CoreQuota.State])
    use(() => UpstreamQuotaService.InMemory(state, clock))
