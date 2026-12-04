package com.histmersion.util.jobs

import com.histmersion.domain.kernel.entity.{Id, IdSource}
import java.time.Clock
import java.util.concurrent.atomic.AtomicReference

final class InMemoryJobServiceSuite extends JobServiceContract:
  protected def withService[A](clock: Clock, ids: IdSource)(use: JobService => A): A =
    use(JobService.InMemory(state = AtomicReference(Map.empty[Id[Job], Job]), clock = clock, ids = ids))
