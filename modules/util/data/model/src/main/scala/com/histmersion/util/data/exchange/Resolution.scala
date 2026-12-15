package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

import scala.caps.SharedCapability

final case class Resolution(
    resolve: Vector[PlanQuestions.Answer],
    editions: Option[PlanQuestions.Editions],
    bundle: Option[Id[Bundle]]
) derives CanEqual:
  def overriddenBy(later: Resolution): Resolution =
    val replaced = later.resolve.map(_.issue).toSet
    Resolution(
      resolve.filterNot(answer => replaced(answer.issue)) ++ later.resolve,
      later.editions.orElse(editions),
      later.bundle.orElse(bundle)
    )

  def forBundle(actual: Id[Bundle]): Either[Problems, MergePlans.Resolutions] =
    if bundle.exists(_ != actual) then Left(NonEmptyVector.one(Resolution.Refused.BundleMismatch(actual)))
    else Right(this.into[MergePlans.Resolutions].withFieldRenamed(_.resolve, _.answers).transform)

object Resolution:
  def empty: Resolution = Resolution(Vector.empty, None, None)

  trait File extends SharedCapability:
    def parse(text: Text): Either[Problems, Resolution]

  type Flag = Flag.T
  object Flag extends Newtype[String, Pure]:
    def parsed(flag: Flag): Either[Problems, PlanQuestions.Answer] =
      val text = unwrap(flag)
      val separator = text.indexOf('=')
      if separator <= 0 || text.take(separator).trim.isEmpty || text.drop(separator + 1).trim.isEmpty then
        Left(NonEmptyVector.one(Refused.Flag(flag)))
      else
        PlanQuestions.Choice
          .read(PlanQuestions.Text.lift.carried(carry(text.drop(separator + 1).trim)))
          .map(choice =>
            PlanQuestions.Answer(
              PlanQuestions.Id.lift.carried(carry(text.take(separator).trim)),
              choice,
              None
            )
          )

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    def template(plan: MergePlanner.Result, current: Resolution): Text =
      val chosen = current.resolve.map(answer => answer.issue -> answer.choice).toMap
      def decision(choice: PlanQuestions.Choice): String = unwrap(lift.carried(choice.wire))
      def options(issue: PlanQuestions.Issue): String = issue.options
        .map { alternative =>
          val argument = issue.suggested.filter(_.kind == alternative).flatMap(_.argument).map(value => s":$value")
          val hint = alternative match
            case PlanQuestions.Alternative.Map => s":${issue.left.fold("<citekey>")(_.label.toString)}"
            case PlanQuestions.Alternative.RenameLeft | PlanQuestions.Alternative.RenameRight |
                PlanQuestions.Alternative.File =>
              ":<value>"
            case PlanQuestions.Alternative.Both | PlanQuestions.Alternative.KeepLeft |
                PlanQuestions.Alternative.KeepRight | PlanQuestions.Alternative.Concat |
                PlanQuestions.Alternative.Hull | PlanQuestions.Alternative.Merge |
                PlanQuestions.Alternative.KeepUnanchored | PlanQuestions.Alternative.Drop =>
              ""
          unwrap(lift.carried(alternative.wire)) + argument.getOrElse(hint)
        }
        .mkString(" | ")
      def line(resolved: PlanQuestions.Resolved): String =
        val issue = resolved.issue
        val what = s"${issue.entity.record} — ${issue.title}".replace("\n", " ")
        val condition = resolved.condition.fold("")(value => s"if ${value.issue} = ${value.when.wire}: ")
        chosen.get(issue.id) match
          case Some(choice)                        => s"  ${issue.id}: ${decision(choice)}    # $condition$what"
          case None if resolved.condition.nonEmpty =>
            s"  # ${issue.id}: ${issue.suggested.fold("")(decision)}    # $condition$what; decide ${options(issue)}"
          case None if issue.severity == PlanQuestions.Severity.Default =>
            val selected = resolved.decision.map(_.choice).orElse(issue.suggested).fold("")(decision)
            s"  # ${issue.id}: $selected    # default — $what; decide ${options(issue)}"
          case None if resolved.decision.exists(_.by == PlanQuestions.DecidedBy.Policy) =>
            s"  # ${issue.id}: ${resolved.decision.fold("")(value => decision(value.choice))}    # by policy — $what"
          case None =>
            s"  ${issue.id}:    # $what; decide ${options(issue)}" +
              issue.suggested.fold("")(choice => s" (suggested: ${decision(choice)})")
      val issues = plan.issues.issues.filter(_.issue.severity != PlanQuestions.Severity.Info)
      val policy = current.editions match
        case Some(PlanQuestions.Editions.Merge)    => "  editions: merge"
        case Some(PlanQuestions.Editions.Separate) => "  editions: separate"
        case None => "  # editions: merge        # every year-gap question at once: merge | separate"
      carry(
        (Vector(
          s"# resolutions for bundle ${plan.manifest.bundleId.toString} from ${plan.manifest.instance.label.fold(plan.manifest.instance.id.toString)(_.toString)} — plan ${plan.hash}",
          "# left = this collection (here), right = the bundle. An id with no value is still open.",
          "# Use with: histmersion merge plan <bundle> --resolutions <this file>",
          s"bundle: ${plan.manifest.bundleId.toString}",
          "policy:",
          policy,
          if issues.isEmpty then "resolve: {}" else "resolve:"
        ) ++ issues.map(line) ++ texts(current)).mkString("", "\n", "\n")
      )

    private def texts(current: Resolution): Vector[String] =
      val written = current.resolve.flatMap(answer => answer.text.map(answer.issue -> _)).sortBy(_._1)
      if written.isEmpty then Vector.empty
      else
        Vector("texts:") ++ written.flatMap { (issue, text) =>
          val value = unwrap(lift.carried(text))
          val chomp = if !value.endsWith("\n") then "-" else if value.endsWith("\n\n") then "+" else ""
          Vector(s"  $issue: |2$chomp") ++ value.stripSuffix("\n").split("\n", -1).toVector.map { line =>
            if line.isEmpty then "" else s"    $line"
          }
        }

  enum Refused extends Problem derives CanEqual:
    case Flag(value: Resolution.Flag)
    case BundleMismatch(actual: Id[Bundle])
    case Malformed(field: PlanQuestions.Text)
    case Unknown(field: PlanQuestions.Text)
    case MissingDecision(issue: PlanQuestions.Id)
    def outcome: Outcome = Outcome.Usage
