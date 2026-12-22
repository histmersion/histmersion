package com.histmersion
package domain.library.workflows

import domain.automation.agents.RunService
import domain.automation.goals.{GoalPlanning, PlanGoal}
import domain.automation.subjects.{OpenWork, Subject}
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import domain.library.acquisition.{Discovery, Work}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import operations.registry.Answers

import io.github.iltotore.iron.constraint.any.Pure

final class GoalPlanningLookup(discovery: Discovery, authorizer: Authorizer, answers: Answers)
    extends GoalPlanning.Upstream:
  import GoalPlanningLookup.*

  def verify(record: RunService.Record, proposed: PlanGoal.Proposed): OpenWork.Plan =
    val looked = proposed.works.map(work =>
      work -> authorizer
        .lend(Grant.LibraryRead, record.row.starter.getOrElse(Principal.Anonymous))(
          discovery.meta(Work.Written.lift.carried(work.doi))
        )
        .flatten
    )
    OpenWork.Plan(
      goal = Subject.lift.carried(record.row.target),
      rationale = proposed.rationale,
      subGoals = proposed.subGoals,
      queries = proposed.queries,
      works = looked.collect {
        case (wanted, Right(found)) if found.work.standing != Work.Standing.Retracted =>
          OpenWork.Work(
            doi = wanted.doi,
            title = found.work.title.map(OpenWork.Text.lift.carried(_)),
            year = found.work.year.flatMap(Number.year),
            authors = found.work.authors.take(6).map(OpenWork.Text.lift.carried(_)),
            citekey = found.held.map(Subject.lift.carried(_)),
            inCorpus = if found.held.nonEmpty then OpenWork.Flag(literal = true) else OpenWork.Flag(literal = false),
            isOa = if found.work.access == Work.Access.Open then OpenWork.Flag(literal = true)
            else OpenWork.Flag(literal = false),
            why = wanted.why
          )
      },
      dropped = proposed.dropped ++ looked.collect {
        case (wanted, Left(problems)) => Text.unverified(wanted.doi, problems, answers)
        case (wanted, Right(found)) if found.work.standing == Work.Standing.Retracted => Text.retracted(wanted.doi)
      }
    )

object GoalPlanningLookup:
  def identifiers: PlanGoal.Identifiers = Identifiers()

  final private class Identifiers extends PlanGoal.Identifiers:
    def doi(value: Subject): Option[Subject] =
      Work.Doi.parsed(Work.Written.lift.carried(value)).map(Subject.lift.carried(_))

  private object Number extends Newtype[Int, Pure]:
    def year(value: Year): Option[OpenWork.Number] = Option.when(value.signed.isValidInt)(
      OpenWork.Number.lift.carried(carry(value.signed.toInt))
    )

  private object Text extends Newtype[String, Pure]:
    def unverified(doi: Subject, problems: Problems, answers: Answers): OpenWork.Text = OpenWork.Text.lift.carried(
      carry(
        s"${doi.shown}: not verified upstream — ${problems.toVector.map(problem => answers.wire(problem).text.shown).mkString("; ")}"
      )
    )
    def retracted(doi: Subject): OpenWork.Text = OpenWork.Text.lift.carried(carry(s"${doi.shown}: retracted upstream"))
