package com.histmersion
package server

import domain.automation.subjects.{SubjectService, SubjectState}
import util.database.SharedState

final class InMemorySubjectServiceSuite extends SubjectServiceContract:
  protected def withService[A](state: SubjectState)(use: SubjectService => A): A =
    use(SubjectService.InMemory(SharedState(state)))
