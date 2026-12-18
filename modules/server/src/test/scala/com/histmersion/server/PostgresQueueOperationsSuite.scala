package com.histmersion
package server

import domain.automation.worklists.{PostgresQueueRepository, QueueService}
import util.data.exchange.Carried
import util.database.{Instance, TestDatabase}
import util.identity.{Ids, OriginService, PostgresOriginRepository}

import java.util.Random

import scala.concurrent.duration.Duration

final class PostgresQueueOperationsSuite extends QueueOperationsContract:
  override def munitTimeout: Duration = Duration(5, "min")

  protected def withQueues[A](use: QueueService => A): A =
    TestDatabase.scratch("queue_operations") { settings =>
      TestDatabase.opened(settings, Instance.Holder("queue-operations")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val here = OriginService(database.transactor, PostgresOriginRepository())
          .here()
          .fold(problems => fail(problems.toString), _.id)
        use(
          QueueService(
            database.transactor,
            PostgresQueueRepository(),
            Carried.Site(TestComposition.clock, Ids(TestComposition.clock, Random(71)), here)
          )
        )
      }
    }
