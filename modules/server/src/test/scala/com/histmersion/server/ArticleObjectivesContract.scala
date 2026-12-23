package com.histmersion
package server

import domain.automation.goals.GoalRecordService
import domain.automation.subjects.{Goal, Item, Subject, SubjectService, SubjectState}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.research.articles.{ResearchState, Slug}
import domain.research.articles.review.{Ledger, LedgerService}
import domain.research.workflows.ArticleObjectives
import util.database.SharedState

import munit.FunSuite

trait ArticleObjectivesContract extends FunSuite:
  protected def withWorld[A](use: CurrencyWorkflowContract.World => A): A

  private given Creator = Creator.unrecorded
  private def value[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)

  test("research's article objective: each goal's linked articles, and the ones whose review passed"):
    withWorld { world =>
      val goal = Goal.Slug("zq-objective")
      val _ = value(
        world.records.put(
          goal,
          GoalRecordService.Put(
            Goal.Title("Articles of an area"),
            Goal.Status.Planned,
            None,
            Vector.empty,
            Vector.empty,
            start = None,
            end = None,
            parent = None
          )
        )
      )
      Vector(
        Goal.Link.Kind.Article -> Subject("zq-passed"),
        Goal.Link.Kind.Article -> Subject("zq-open"),
        Goal.Link.Kind.Source -> Subject("zq2019_tin")
      ).foreach((kind, ref) => value(world.records.link(goal, kind, ref, None)))
      val ledgers = LedgerService.InMemory(SharedState(ResearchState.empty))
      given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
      Vector(Slug("zq-passed"), Slug("zq-open")).foreach(slug =>
        value(ledgers.put(Ledger(slug, Vector.empty, Vector.empty, None), Creator.unrecorded))
      )
      val automation = SubjectService.InMemory(SharedState(SubjectState.empty))
      val objectives = ArticleObjectives(world.goals, ledgers, automation, ArticleObjectives.Compiles.none)
      assertEquals(
        value(objectives.linked).get(goal).map(_.toSet),
        Some(Set(Subject("zq-passed"), Subject("zq-open")))
      )
      assertEquals(
        value(objectives.finished(Set(Subject("zq-passed"), Subject("zq-open"), Subject("zq-unknown")))),
        Set(Subject("zq-passed"), Subject("zq-open"))
      )
      assertEquals(ArticleObjectives.kinds.head, Item.Kind("article-review"))
    }
