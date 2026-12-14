package com.histmersion
package server.logging

import domain.kernel.entity.IdSource
import util.database.SharedState
import util.log.LogService
import util.log.LogService.Event

import java.time.Clock

final class InMemoryLogServiceSuite extends LogServiceContract:
  protected def withService[A](clock: Clock, ids: IdSource, journal: Event.Journal)(
      use: (LogService, LogServiceContract.Triggers) => A
  ): A =
    val service = LogService.InMemory(SharedState(LogService.State.empty), journal, clock, ids)
    val triggers = new LogServiceContract.Triggers:
      def staged(log: LogService, write: LogServiceContract.Staged): Unit = service.staged(write.event)
      def tallied(log: LogService, tally: Event.Tally): Unit = service.tallied(tally)
    use(service, triggers)
