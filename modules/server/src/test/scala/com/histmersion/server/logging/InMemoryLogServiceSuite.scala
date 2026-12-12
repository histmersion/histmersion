package com.histmersion.server.logging

import com.histmersion.domain.kernel.entity.IdSource
import com.histmersion.util.log.{Event, LogService}
import java.time.Clock
import java.util.concurrent.atomic.AtomicReference

final class InMemoryLogServiceSuite extends LogServiceContract:
  protected def withService[A](clock: Clock, ids: IdSource, journal: Event.Journal)(
      use: (LogService, LogServiceContract.Triggers) => A
  ): A =
    val service = LogService.InMemory(AtomicReference(LogService.State.empty), journal, clock, ids)
    val triggers = new LogServiceContract.Triggers:
      def staged(log: LogService, write: LogServiceContract.Staged): Unit = service.staged(write.event)
      def tallied(log: LogService, tally: Event.Tally): Unit = service.tallied(tally)
    use(service, triggers)
