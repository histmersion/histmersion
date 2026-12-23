package com.histmersion
package domain.automation.goals

import domain.automation.agents.RunSteps
import domain.automation.subjects.{Goal, OpenWork, Subject}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

import scala.annotation.tailrec

object PlanGoal:
  final case class Answer(
      rationale: OpenWork.Text,
      subGoals: Vector[OpenWork.SubGoal],
      queries: Vector[OpenWork.Text],
      works: Vector[Work]
  ) derives CanEqual
  final case class Work(doi: Subject, why: OpenWork.Text) derives CanEqual
  final case class Proposed(
      rationale: OpenWork.Text,
      subGoals: Vector[OpenWork.SubGoal],
      queries: Vector[OpenWork.Text],
      works: Vector[Work],
      dropped: Vector[OpenWork.Text]
  ) derives CanEqual

  trait Identifiers:
    def doi(value: Subject): Option[Subject]

  final case class Caps(subGoals: Limit, queries: Limit, works: Limit, queryChars: Limit)
  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]:
    def capped(asked: Option[Limit], configured: Limit): Limit =
      carry(asked.fold(unwrap(configured))(unwrap).max(0).min(unwrap(configured).max(0)))
    private[PlanGoal] def first[A](limit: Limit, values: Vector[A]): Vector[A] = values.take(unwrap(limit).max(0))
    private[PlanGoal] def exceeded[A](limit: Limit, values: Vector[A]): Boolean = values.size > unwrap(limit).max(0)
    private[PlanGoal] def permits(limit: Limit, query: OpenWork.Text): Boolean =
      Words.size(query) <= unwrap(limit).max(0)

  def check(
      answer: Answer,
      goal: Goal.Slug,
      taken: Set[Goal.Slug],
      knownQueries: Set[OpenWork.Text],
      caps: Caps,
      identifiers: Identifiers,
      round: RunSteps.Round
  ): Either[RunSteps.Feedback, Proposed] =
    val (children, childErrors, childDrops) = checkedChildren(answer.subGoals, goal, taken)
    val (queries, queryErrors, queryDrops) = checkedQueries(answer.queries, knownQueries, caps.queryChars)
    val (works, workErrors) = checkedWorks(answer.works, identifiers)
    val errors = childErrors ++ queryErrors ++ workErrors ++
      Option.when(Limit.exceeded(caps.subGoals, children))(OpenWork.Text("too many sub-goals")) ++
      Option.when(Limit.exceeded(caps.queries, queries))(OpenWork.Text("too many queries")) ++
      Option.when(Limit.exceeded(caps.works, works))(OpenWork.Text("too many works")) ++
      Option.when(answer.subGoals.isEmpty && answer.queries.isEmpty && answer.works.isEmpty)(
        OpenWork.Text("give a plan: sub-goals, queries or works")
      ) ++ Option.when(Words.blank(answer.rationale))(OpenWork.Text("give the plan's rationale"))
    if errors.nonEmpty && round == RunSteps.Round.More then Left(Words.feedback(errors))
    else
      Right(
        Proposed(
          rationale = Words.trimmed(answer.rationale),
          subGoals = Limit.first(caps.subGoals, children),
          queries = Limit.first(caps.queries, queries),
          works = Limit.first(caps.works, works),
          dropped = childDrops ++ queryDrops ++ errors
        )
      )

  private def checkedChildren(
      values: Vector[OpenWork.SubGoal],
      goal: Goal.Slug,
      taken: Set[Goal.Slug]
  ): (Vector[OpenWork.SubGoal], Vector[OpenWork.Text], Vector[OpenWork.Text]) =
    @tailrec def next(
        pending: List[OpenWork.SubGoal],
        accepted: Vector[OpenWork.SubGoal],
        errors: Vector[OpenWork.Text],
        dropped: Vector[OpenWork.Text]
    ): (Vector[OpenWork.SubGoal], Vector[OpenWork.Text], Vector[OpenWork.Text]) = pending match
      case Nil           => (accepted, errors, dropped)
      case child :: rest =>
        Goal.Slug.named(Goal.Slug.lift.carried(child.slug)) match
          case None => next(rest, accepted, errors = errors :+ Words.badSlug(child.slug), dropped = dropped)
          case Some(_) if Words.blank(child.title) =>
            next(rest, accepted, errors = errors :+ OpenWork.Text("give a sub-goal title"), dropped = dropped)
          case Some(slug) if slug == goal || taken(slug) || accepted.exists(_.slug == Subject.lift.carried(slug)) =>
            next(rest, accepted, errors = errors, dropped = dropped :+ Words.taken(slug))
          case Some(slug) =>
            next(
              rest,
              accepted :+ OpenWork.SubGoal(
                Subject.lift.carried(slug),
                Words.trimmed(child.title),
                child.notes.map(Words.trimmed).filterNot(Words.blank),
                child.tags.map(Words.trimmed).filterNot(Words.blank).distinct
              ),
              errors = errors,
              dropped = dropped
            )
    next(values.toList, Vector.empty, errors = Vector.empty, dropped = Vector.empty)

  private def checkedQueries(
      values: Vector[OpenWork.Text],
      known: Set[OpenWork.Text],
      limit: Limit
  ): (Vector[OpenWork.Text], Vector[OpenWork.Text], Vector[OpenWork.Text]) =
    val prior = known.map(Words.folded)
    @tailrec def next(
        pending: List[OpenWork.Text],
        accepted: Vector[OpenWork.Text],
        errors: Vector[OpenWork.Text],
        dropped: Vector[OpenWork.Text]
    ): (Vector[OpenWork.Text], Vector[OpenWork.Text], Vector[OpenWork.Text]) = pending match
      case Nil         => (accepted, errors, dropped)
      case raw :: rest =>
        val query = Words.query(raw)
        if Words.blank(query) then
          next(rest, accepted = accepted, errors = errors :+ OpenWork.Text("give a search query"), dropped = dropped)
        else if !Limit.permits(limit, query) then
          next(
            rest,
            accepted = accepted,
            errors = errors :+ OpenWork.Text("shorten the search query"),
            dropped = dropped
          )
        else if accepted.exists(value => Words.folded(value) == Words.folded(query)) then
          next(rest, accepted = accepted, errors = errors, dropped = dropped)
        else if prior(Words.folded(query)) then
          next(rest, accepted = accepted, errors = errors, dropped = dropped :+ Words.linked(query))
        else next(rest, accepted = accepted :+ query, errors = errors, dropped = dropped)
    next(values.toList, accepted = Vector.empty, errors = Vector.empty, dropped = Vector.empty)

  private def checkedWorks(values: Vector[Work], identifiers: Identifiers): (Vector[Work], Vector[OpenWork.Text]) =
    @tailrec def next(
        pending: List[Work],
        accepted: Vector[Work],
        errors: Vector[OpenWork.Text]
    ): (Vector[Work], Vector[OpenWork.Text]) = pending match
      case Nil          => (accepted, errors)
      case work :: rest =>
        identifiers.doi(work.doi) match
          case None                                       => next(rest, accepted, errors :+ Words.badDoi(work.doi))
          case Some(doi) if accepted.exists(_.doi == doi) => next(rest, accepted, errors)
          case Some(doi) => next(rest, accepted :+ Work(doi, Words.trimmed(work.why)), errors)
    next(values.toList, Vector.empty, Vector.empty)

  private object Words extends Newtype[String, Pure]:
    private[PlanGoal] def trimmed(value: OpenWork.Text): OpenWork.Text =
      OpenWork.Text.lift.carried(carry(unwrap(lift.carried(value)).trim))
    private[PlanGoal] def blank(value: OpenWork.Text): Boolean = unwrap(lift.carried(value)).trim.isEmpty
    private[PlanGoal] def size(value: OpenWork.Text): Int = unwrap(lift.carried(value)).length
    private[PlanGoal] def query(value: OpenWork.Text): OpenWork.Text =
      OpenWork.Text.lift.carried(carry(unwrap(lift.carried(value)).trim.replaceAll("\\s+", " ")))
    private[PlanGoal] def folded(value: OpenWork.Text): T = carry(
      unwrap(lift.carried(query(value))).toLowerCase(Locale.ROOT)
    )
    private[PlanGoal] def feedback(errors: Vector[OpenWork.Text]): RunSteps.Feedback =
      RunSteps.Feedback.lift.carried(carry(errors.map(value => unwrap(lift.carried(value))).mkString("; ")))
    private[PlanGoal] def badSlug(slug: Subject): OpenWork.Text =
      OpenWork.Text.lift.carried(carry(s"invalid sub-goal slug '${unwrap(lift.carried(slug))}'"))
    private[PlanGoal] def taken(slug: Goal.Slug): OpenWork.Text =
      OpenWork.Text.lift.carried(
        carry(s"sub-goal '${unwrap(lift.carried(slug))}' is the goal itself, already taken or proposed twice")
      )
    private[PlanGoal] def linked(query: OpenWork.Text): OpenWork.Text =
      OpenWork.Text.lift.carried(carry(s"query '${unwrap(lift.carried(query))}' is already linked to the goal"))
    private[PlanGoal] def badDoi(doi: Subject): OpenWork.Text =
      OpenWork.Text.lift.carried(carry(s"give a valid DOI: '${unwrap(lift.carried(doi))}'"))
