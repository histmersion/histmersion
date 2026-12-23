package com.histmersion
package server

import domain.automation.autopilot.AutopilotService
import util.database.SharedMemory

import java.time.Clock

final class InMemoryAutopilotServiceSuite extends AutopilotServiceContract:
  protected def withAutopilot[A](clock: Clock)(use: AutopilotService => A): A =
    val memory = SharedMemory()
    use(AutopilotService.InMemory(memory.cell(AutopilotService.Record.off), clock))
