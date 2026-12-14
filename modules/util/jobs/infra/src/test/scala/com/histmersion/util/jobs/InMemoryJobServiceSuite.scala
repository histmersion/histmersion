package com.histmersion
package util.jobs

import domain.kernel.entity.{Id, IdSource}
import util.database.SharedState

import java.time.Clock

final class InMemoryJobServiceSuite extends JobServiceContract:
  protected def withService[A](clock: Clock, ids: IdSource)(use: JobService => A): A =
    use(JobService.InMemory(state = SharedState(Map.empty[Id[Job], Job]), clock = clock, ids = ids))
