package com.histmersion
package server

import domain.automation.agents.LeaseService
import util.database.SharedMemory

final class InMemoryLeaseSuite extends LeaseServiceContract:
  protected def scheduleSteps: Int = 2000

  protected def withLeases[A](use: (LeaseService, LeaseServiceContract.Moving) => A): A =
    val clock = LeaseServiceContract.moving
    use(LeaseService.InMemory(SharedMemory().cell(Map.empty), clock), clock)
