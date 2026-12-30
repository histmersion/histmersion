package com.histmersion
package server

import domain.automation.models.ModelCooldownService
import util.database.SharedMemory

final class InMemoryModelCooldownSuite extends ModelCooldownServiceContract:
  protected def withCooldowns[A](use: ModelCooldownService => A): A =
    use(ModelCooldownService.InMemory(SharedMemory().cell(Map.empty)))
