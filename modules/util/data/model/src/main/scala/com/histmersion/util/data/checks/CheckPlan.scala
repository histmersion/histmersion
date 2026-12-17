package com.histmersion
package util.data.checks

import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import util.data.registry.{Contribution, Registry}
import util.nonempty.NonEmptyVector

final case class CheckPlan private (registered: Vector[CheckPlan.Owned], served: Vector[CheckPlan.Served]):
  private def ordered: Vector[CheckPlan.Owned] = registered.sortBy(_.rule.report)

  private def isServed(owned: CheckPlan.Owned): Boolean =
    served.contains(CheckPlan.Served(owned.owner, owned.rule.name))

  def rules: Vector[Rule.Name] = ordered.map(_.rule.name)

  def unserved: Vector[Rule.Name] = ordered.filterNot(isServed).map(_.rule.name)

  def reports(requested: Vector[Rule.Name]): Either[Problems, Vector[CheckPlan.Owned]] =
    val asked = Rule.Name.asked(requested)
    if asked.isEmpty then Right(ordered.filter(isServed))
    else
      val unknown = asked.filterNot(name => rules.contains(Rule.Name.normalised(name)))
      if unknown.nonEmpty then Left(NonEmptyVector.one(CheckPlan.Problem.Unknown(asked = unknown, known = rules)))
      else
        val chosen = asked.map(Rule.Name.normalised).distinct.flatMap(name => ordered.filter(_.rule.name == name))
        servedOnly(chosen)

  def fixes(requested: Vector[Rule.Name]): Either[Problems, Vector[CheckPlan.Owned]] =
    val named = Rule.Name.asked(requested).map(Rule.Name.normalised).toSet
    val chosen = ordered
      .filter(owned =>
        owned.rule.fix.exists(fix => fix.selection == Rule.Selection.EveryFix || named.contains(owned.rule.name))
      )
      .sortBy(_.rule.fix.map(_.rank))
    servedOnly(chosen)

  private def servedOnly(chosen: Vector[CheckPlan.Owned]): Either[Problems, Vector[CheckPlan.Owned]] =
    val missing = chosen.filterNot(isServed).map(_.rule.name)
    if missing.isEmpty then Right(chosen)
    else Left(NonEmptyVector.one(CheckPlan.Problem.Unserved(missing)))

object CheckPlan:
  final case class Owned(owner: Contribution.Owner, rule: Rule) derives CanEqual

  final case class Served(owner: Contribution.Owner, rule: Rule.Name) derives CanEqual

  enum Problem extends KernelProblem derives CanEqual:
    case Unknown(asked: Vector[Rule.Name], known: Vector[Rule.Name])
    case Unserved(rules: Vector[Rule.Name])
    case Unregistered(owner: Contribution.Owner, rule: Rule.Name)
    case Unanswered(rule: Rule.Name)

    def outcome: Outcome = this match
      case Unknown(_, _)      => Outcome.Usage
      case Unserved(_)        => Outcome.Unavailable
      case Unregistered(_, _) => Outcome.Fault
      case Unanswered(_)      => Outcome.Fault

  def of(registry: Registry, served: Vector[Served]): Either[Problems, CheckPlan] =
    val registered = registry.checks.map((owner, rule) => Owned(owner, rule))
    val foreign = served
      .filterNot(entry => registered.exists(owned => owned.owner == entry.owner && owned.rule.name == entry.rule))
      .map(entry => Problem.Unregistered(entry.owner, entry.rule))
    NonEmptyVector.from(foreign).toLeft(CheckPlan(registered = registered, served = served.distinct))
