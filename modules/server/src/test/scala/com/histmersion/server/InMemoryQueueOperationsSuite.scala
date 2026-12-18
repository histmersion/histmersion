package com.histmersion
package server

import domain.automation.worklists.QueueService
import util.data.exchange.Carried
import util.database.SharedMemory
import util.identity.Ids

import java.util.Random

final class InMemoryQueueOperationsSuite extends QueueOperationsContract:
  protected def withQueues[A](use: QueueService => A): A =
    use(
      QueueService.InMemory(
        SharedMemory().cell(Vector.empty),
        Carried.Site(TestComposition.clock, Ids(TestComposition.clock, Random(71)), TestComposition.origin)
      )
    )
