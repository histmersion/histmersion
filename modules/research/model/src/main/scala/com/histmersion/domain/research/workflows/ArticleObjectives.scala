package com.histmersion
package domain.research.workflows

import domain.automation.goals.{GoalService, StoredGoal}
import domain.automation.subjects.{Goal, Item, Subject, SubjectService}
import domain.automation.workflows.ObjectiveProgress
import domain.kernel.problem.Problems
import domain.research.articles.Slug
import domain.research.articles.review.{Ledger, LedgerService, Review}

import hearth.kindlings.optics.syntax.*

final class ArticleObjectives(
    goals: GoalService,
    ledgers: LedgerService,
    automation: SubjectService,
    compiles: ArticleObjectives.Compiles
) extends ObjectiveProgress:
  def objective: ObjectiveProgress.Objective = ObjectiveProgress.Objective("articles")

  def linked: Either[Problems, Map[Goal.Slug, Vector[Subject]]] =
    goals.snapshot.map(state => ArticleObjectives.articles(state.goals))

  def finished(subjects: Set[Subject]): Either[Problems, Set[Subject]] =
    val slugs = subjects.flatMap(subject => Slug.lift.parsed(subject).toOption)
    val targets = slugs.map(Subject.lift.carried(_))
    for
      settled <- ledgers.settled(slugs)
      items <- ArticleObjectives.kinds.foldLeft[Either[Problems, Vector[Item]]](Right(Vector.empty))((before, kind) =>
        for done <- before; found <- automation.items(Review.manager, kind, targets) yield done ++ found.values
      )
    yield ArticleObjectives.cleared(settled, items).map(Subject.lift.carried(_))

  def facts(asked: Set[Goal.Slug]): Either[Problems, Map[Goal.Slug, ObjectiveProgress.Facts]] =
    for
      links <- linked
      passed <- finished(links.view.filterKeys(asked.contains).values.flatten.toSet)
      open <- compiles.open(asked)
    yield
      val counted = ArticleObjectives.counted(links.view.filterKeys(asked.contains).toMap, passed)
      open.foldLeft(counted)((facts, found) =>
        val (goal, count) = found
        facts.updated(goal, facts.getOrElse(goal, ObjectiveProgress.Facts.none).modify(_.compileOpen).setTo(count))
      )

object ArticleObjectives:
  trait Compiles:
    def open(goals: Set[Goal.Slug]): Either[Problems, Map[Goal.Slug, ObjectiveProgress.Count]]

  object Compiles:
    def none: Compiles = new Compiles:
      def open(goals: Set[Goal.Slug]): Either[Problems, Map[Goal.Slug, ObjectiveProgress.Count]] = Right(Map.empty)

  def counted(
      articles: Map[Goal.Slug, Vector[Subject]],
      passed: Set[Subject]
  ): Map[Goal.Slug, ObjectiveProgress.Facts] =
    articles.transform((_, subjects) =>
      ObjectiveProgress.Facts.none
        .modify(_.articles)
        .setTo(ObjectiveProgress.Count.size(subjects))
        .modify(_.unreviewed)
        .setTo(ObjectiveProgress.Count.size(subjects.filterNot(passed.contains)))
    )

  def kinds: Vector[Item.Kind] = Vector(Review.kind, Item.Kind("infer-filter"), Item.Kind("article-extend"))

  def articles(goals: Vector[StoredGoal]): Map[Goal.Slug, Vector[Subject]] =
    goals
      .filter(_.links.exists(_.kind == Goal.Link.Kind.Article))
      .map(stored => stored.goal.slug -> stored.links.filter(_.kind == Goal.Link.Kind.Article).map(_.ref).distinct)
      .toMap

  def passed(ledgers: Map[Slug, Ledger], items: Vector[Item]): Set[Slug] =
    cleared(ledgers.collect { case (slug, ledger) if ledger.openMajors.isEmpty => slug }.toSet, items)

  def cleared(settled: Set[Slug], items: Vector[Item]): Set[Slug] =
    val busy = items
      .filter(item => Set(Item.Status.Pending, Item.Status.Held, Item.Status.Active).contains(item.status))
      .flatMap(item => Slug.lift.parsed(item.target).toOption)
      .toSet
    settled.filterNot(busy.contains)
