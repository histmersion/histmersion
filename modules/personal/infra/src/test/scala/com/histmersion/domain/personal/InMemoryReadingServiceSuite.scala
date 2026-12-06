package com.histmersion.domain.personal

import com.histmersion.util.identity.Reference
import java.util.concurrent.atomic.AtomicReference

final class InMemoryReadingServiceSuite extends ReadingServiceContract:
  protected def withService[A](site: ReadingService.Site)(use: ReadingService => A): A =
    use(
      ReadingService.InMemory(
        state = AtomicReference(Map.empty[(Personal.Owner, Reference.Kind, Target.Key), ReadMark]),
        site = site
      )
    )
