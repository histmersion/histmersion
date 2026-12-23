package com.histmersion
package domain.automation.workflows

import domain.automation.subjects.{Goal, Subject}
import domain.kernel.problem.Problems
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

trait ObjectiveProgress:
  def objective: ObjectiveProgress.Objective
  def linked: Either[Problems, Map[Goal.Slug, Vector[Subject]]]
  def finished(subjects: Set[Subject]): Either[Problems, Set[Subject]]
  def facts(goals: Set[Goal.Slug]): Either[Problems, Map[Goal.Slug, ObjectiveProgress.Facts]]

object ObjectiveProgress:
  type Objective = Objective.T
  object Objective extends Newtype[String, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def none: Count = Count(0)
    def size(of: Iterable[?]): Count = carry(of.size)
    private[automation] def fewer(count: Count, than: Count): Boolean = unwrap(count) < unwrap(than).max(1)
    extension (count: Count)
      private[ObjectiveProgress] def plus(other: Count): Count = carry(unwrap(count) + unwrap(other))

  final case class Facts(sources: Count, articles: Count, unreviewed: Count, compileOpen: Count) derives CanEqual

  object Facts:
    def none: Facts =
      Facts(sources = Count.none, articles = Count.none, unreviewed = Count.none, compileOpen = Count.none)

    def joined(one: Facts, other: Facts): Facts =
      Facts(
        sources = one.sources.plus(other.sources),
        articles = one.articles.plus(other.articles),
        unreviewed = one.unreviewed.plus(other.unreviewed),
        compileOpen = one.compileOpen.plus(other.compileOpen)
      )

  def gathered(
      objectives: Vector[ObjectiveProgress],
      goals: Set[Goal.Slug]
  ): Either[Problems, Map[Goal.Slug, Facts]] =
    objectives.foldLeft[Either[Problems, Map[Goal.Slug, Facts]]](Right(goals.map(_ -> Facts.none).toMap))(
      (done, objective) =>
        for
          kept <- done
          found <- objective.facts(goals)
        yield kept.map((goal, facts) =>
          goal -> found.get(goal).fold(facts)(more => Facts.joined(one = facts, other = more))
        )
    )
