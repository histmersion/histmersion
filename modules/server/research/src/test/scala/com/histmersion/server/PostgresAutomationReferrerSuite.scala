package com.histmersion
package server

import domain.automation.goals.{GoalService, PostgresGoalRepository}
import domain.automation.subjects.{Goal, Subject}
import domain.automation.worklists.{PostgresQueueRepository, QueueService}
import domain.kernel.problem.Problems
import domain.library.sources.{
  ArticleMentions,
  AutomationSourceReferrer,
  Body,
  PostgresSourceRepository,
  Source,
  SourceService
}
import util.data.exchange.Carried
import util.database.{Instance, TestDatabase}
import util.identity.{Ids, OriginService, PostgresOriginRepository}

import java.util.Random

import scala.concurrent.duration.Duration

final class PostgresAutomationReferrerSuite extends AutomationReferrerContract:
  import AutomationReferrerContract.*

  override def munitTimeout: Duration = Duration(5, "min")

  protected def withWorld[A](refusing: SourceReferralContract.Refusal)(use: World => A): A =
    TestDatabase.scratch("automation_referrers") { settings =>
      TestDatabase.opened(settings, Instance.Holder("automation-referrers")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val here = OriginService(database.transactor, PostgresOriginRepository())
          .here()
          .fold(problems => fail(problems.toString), _.id)
        val placed = Carried.Site(TestComposition.clock, Ids(TestComposition.clock, Random(43)), here)
        val references = GoalService.References(PostgresGoalRepository())
        val referrers = Vector(
          AutomationSourceReferrer(
            references,
            QueueService.Worklog(PostgresQueueRepository(), placed),
            TestComposition.clock
          )
        ) ++ (refusing match
          case SourceReferralContract.Refusal.None          => Vector.empty
          case SourceReferralContract.Refusal.AfterResearch => Vector(SourceReferralContract.Refusing()))
        use(
          World(
            sources = SourceService(
              transactor = database.transactor,
              repository = PostgresSourceRepository(),
              site = SourceService.Site(
                clock = TestComposition.clock,
                passages = TestComposition.passages,
                fullText = Body.Length(60000),
                chunk = Body.Length(4000),
                mentions = ArticleMentions.none,
                ids = Ids(TestComposition.clock, Random(67)),
                origin = here
              ),
              referrers = Source.Referrer.Registry(referrers)
            ),
            goals = GoalService(database.transactor, PostgresGoalRepository()),
            queues = QueueService(database.transactor, PostgresQueueRepository(), placed),
            follow = new Following:
              def apply(from: Subject, to: Subject): Either[Problems, Vector[Goal.Link]] =
                database.transactor.write(references.followed(Goal.Link.Kind.Article, from = from, to = to))
          )
        )
      }
    }
