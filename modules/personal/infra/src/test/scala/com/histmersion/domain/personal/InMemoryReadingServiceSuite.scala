package com.histmersion
package domain.personal

import util.database.SharedState
import util.identity.Reference

final class InMemoryReadingServiceSuite extends ReadingServiceContract:
  protected def withService[A](site: ReadingService.Site)(use: ReadingService => A): A =
    use(
      ReadingService.InMemory(
        state = SharedState(Map.empty[(Personal.Owner, Reference.Kind, Target.Key), ReadMark]),
        initial = site
      )
    )
