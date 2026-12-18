package com.histmersion
package server

import domain.automation.goals.GoalService
import domain.automation.subjects.{Goal, Subject}
import domain.automation.worklists.QueueService
import domain.kernel.database.WriteTx
import domain.kernel.problem.Problems
import domain.library.LibraryState
import domain.library.sources.{ArticleMentions, AutomationSourceReferrer, Body, Source, SourceService}
import util.database.SharedMemory
import util.identity.{IdentityExchange, Ids}

import java.util.Random

final class InMemoryAutomationReferrerSuite extends AutomationReferrerContract:
  import AutomationReferrerContract.*

  protected def withWorld[A](refusing: SourceReferralContract.Refusal)(use: World => A): A =
    val memory = SharedMemory()
    val goalState = memory.cell(GoalService.State.empty)
    val queues = QueueService.InMemory(memory.cell(Vector.empty), site(43))
    val references = GoalService.References.InMemory(goalState, site(47))
    val referrers = Vector(AutomationSourceReferrer.Held(references, queues, TestComposition.clock)) ++
      (refusing match
        case SourceReferralContract.Refusal.None          => Vector.empty
        case SourceReferralContract.Refusal.AfterResearch => Vector(SourceReferralContract.Refusing()))
    use(
      World(
        sources = SourceService.InMemory(
          state = memory.cell(LibraryState.empty),
          initial = SourceService.Site(
            clock = TestComposition.clock,
            passages = TestComposition.passages,
            fullText = Body.Length(60000),
            chunk = Body.Length(4000),
            mentions = ArticleMentions.none,
            ids = Ids(TestComposition.clock, Random(67)),
            origin = TestComposition.origin
          ),
          referrers = Source.Referrer.Holding(referrers)
        ),
        goals = GoalService.InMemory(
          goalState,
          IdentityExchange.InMemory(memory.cell(IdentityExchange.State.empty)),
          site(53)
        ),
        queues = queues,
        follow = new Following:
          def apply(from: Subject, to: Subject): Either[Problems, Vector[Goal.Link]] =
            given WriteTx = new WriteTx {}
            references.followed(Goal.Link.Kind.Article, from = from, to = to)
      )
    )
