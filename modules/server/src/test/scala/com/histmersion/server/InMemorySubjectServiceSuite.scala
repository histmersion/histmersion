package com.histmersion.server

import com.histmersion.domain.automation.subjects.{SubjectService, SubjectState}
import java.util.concurrent.atomic.AtomicReference

final class InMemorySubjectServiceSuite extends SubjectServiceContract:
  protected def withService[A](state: SubjectState)(use: SubjectService => A): A =
    use(SubjectService.InMemory(AtomicReference(state)))
