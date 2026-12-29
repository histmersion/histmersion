package com.histmersion
package domain.research.workflows

import domain.automation.managers.{Manager, ManagerService, Steering}
import domain.automation.subjects.Goal
import domain.automation.workflows.{ManagerKindDefinition, ObjectiveProgress}
import domain.kernel.problem.{Outcome, Problems}
import domain.research.articles.{Article, Slug}

final class PlannedCompiles(managers: ManagerService, specs: PlannedCompiles.Specs)
    extends ProposeArticles.Planned,
      ArticleObjectives.Compiles:
  def open(goals: Set[Goal.Slug]): Either[Problems, Map[Goal.Slug, ObjectiveProgress.Count]] =
    goals.toVector
      .sorted(using Goal.Slug.listed)
      .foldLeft[Either[Problems, Vector[(Goal.Slug, Manager.Id)]]](Right(Vector.empty))((done, goal) =>
        for
          kept <- done
          id <- Steering.identity(PlannedCompiles.seed, Some(goal))
        yield kept :+ (goal -> id)
      )
      .flatMap { seeds =>
        managers.itemsOf(seeds.map(_._2).toSet, Set.empty).map { items =>
          val open = items
            .filter(item => item.kind == PlannedCompiles.compile && PlannedCompiles.unsettled(item.status))
            .groupBy(_.manager)
          seeds.map((goal, id) => goal -> ObjectiveProgress.Count.size(open.getOrElse(id, Vector.empty))).toMap
        }
      }

  def planned(area: Vector[Goal.Slug]): Either[Problems, Vector[ArticlePlanning.Existing]] =
    area
      .foldLeft[Either[Problems, Vector[Manager.Item]]](Right(Vector.empty))((done, goal) =>
        for
          kept <- done
          found <- compiles(goal)
        yield kept ++ found
      )
      .map(items =>
        items
          .flatMap(item =>
            for
              spec <- specs.read(item.state)
              slug <- Slug.stated(Slug.Asked.lift.carried(item.target)).toOption
            yield ArticlePlanning.Existing(slug, spec.title, spec.filter, Vector.empty)
          )
          .distinctBy(_.slug)
      )

  private def compiles(goal: Goal.Slug): Either[Problems, Vector[Manager.Item]] =
    Steering
      .identity(PlannedCompiles.seed, Some(goal))
      .flatMap(id =>
        managers.items(id, Set.empty) match
          case Left(problems) if problems.toVector.forall(_.outcome == Outcome.NotFound) => Right(Vector.empty)
          case Left(problems)                                                            => Left(problems)
          case Right(items)                                                              =>
            Right(
              items
                .filter(item => item.kind == PlannedCompiles.compile && PlannedCompiles.counted(item.status))
                .sorted(using Manager.Item.listed)
            )
      )

object PlannedCompiles:
  final case class Spec(title: Article.Title, filter: Option[Article.Filter]) derives CanEqual

  trait Specs:
    def read(state: Manager.Item.State): Option[Spec]

  def seed: ManagerKindDefinition.Kind = ManagerKindDefinition.Kind("seed")

  def compile: ManagerKindDefinition.Item = ManagerKindDefinition.Item("article-compile")

  private def unsettled(status: Manager.Item.Status): Boolean = status match
    case Manager.Item.Status.Pending | Manager.Item.Status.Held | Manager.Item.Status.Active => true
    case Manager.Item.Status.Done | Manager.Item.Status.Stopped | Manager.Item.Status.Failed |
        Manager.Item.Status.Cancelled =>
      false

  private def counted(status: Manager.Item.Status): Boolean = status match
    case Manager.Item.Status.Pending | Manager.Item.Status.Held | Manager.Item.Status.Active |
        Manager.Item.Status.Done =>
      true
    case Manager.Item.Status.Stopped | Manager.Item.Status.Failed | Manager.Item.Status.Cancelled => false
