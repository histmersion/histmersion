package com.histmersion
package util.jobs

import domain.kernel.entity.Id
import util.database.SharedState

final class InMemoryRunJobQueriesSuite extends RunJobQueriesContract:
  protected def withJobs[A](use: RunJobs => A): A =
    use(RunJobs.InMemory(SharedState(Map.empty[Id[RunJobs.Row], RunJobs.Row])))
