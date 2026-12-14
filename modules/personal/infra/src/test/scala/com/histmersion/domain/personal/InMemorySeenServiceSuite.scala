package com.histmersion
package domain.personal

import util.database.SharedState

import java.time.Clock

final class InMemorySeenServiceSuite extends SeenServiceContract:
  protected def withService[A](clock: Clock)(use: SeenService => A): A =
    use(SeenService.InMemory(state = SharedState(Map.empty[Seen.Board, Personal.Time]), clock = clock))
