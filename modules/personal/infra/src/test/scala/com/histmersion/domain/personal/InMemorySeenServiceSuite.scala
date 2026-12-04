package com.histmersion.domain.personal

import java.time.Clock
import java.util.concurrent.atomic.AtomicReference

final class InMemorySeenServiceSuite extends SeenServiceContract:
  protected def withService[A](clock: Clock)(use: SeenService => A): A =
    use(SeenService.InMemory(state = AtomicReference(Map.empty[Seen.Board, Personal.Time]), clock = clock))
