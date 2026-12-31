package com.histmersion
package server

import domain.automation.subjects.{OpenWork, OpenWorkService}
import util.database.SharedState

final class InMemoryOpenWorkServiceSuite extends OpenWorkServiceContract:
  protected def withService[A](snapshot: OpenWork.Snapshot)(use: OpenWorkService => A): A =
    use(OpenWorkService.InMemory(SharedState(snapshot)))
