package com.histmersion
package util.data.checks

import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.data.registry.Registry
import util.nonempty.NonEmptyVector

trait LintService:
  def rules: Vector[Rule.Name]
  def unserved: Vector[Rule.Name]
  def report(requested: Vector[Rule.Name], limit: LintReport.Limit)(using
      Granted.LibraryRead,
      Granted.ResearchRead,
      Granted.CatalogueRead,
      Granted.MediaRead
  ): Either[Problems, Vector[LintReport]]
  def fix(requested: Vector[Rule.Name])(using
      Granted.LibraryWrite,
      Granted.ResearchWrite,
      Granted.CatalogueWrite
  ): Either[Problems, Fixed]

object LintService:
  def apply(registry: Registry, owners: Vector[Checks]): Either[Problems, LintService] =
    planned(registry, owners).map(plan => Implementation(plan, owners))

  def memory(registry: Registry, owners: Vector[Checks]): Either[Problems, InMemory] =
    planned(registry, owners).map(plan => InMemory(plan, owners))

  private def planned(registry: Registry, owners: Vector[Checks]): Either[Problems, CheckPlan] =
    CheckPlan.of(registry, owners.flatMap(checks => checks.served.map(rule => CheckPlan.Served(checks.owner, rule))))

  final private class Implementation(plan: CheckPlan, owners: Vector[Checks]) extends LintService:
    def rules: Vector[Rule.Name] = plan.rules
    def unserved: Vector[Rule.Name] = plan.unserved
    def report(requested: Vector[Rule.Name], limit: LintReport.Limit)(using
        Granted.LibraryRead,
        Granted.ResearchRead,
        Granted.CatalogueRead,
        Granted.MediaRead
    ): Either[Problems, Vector[LintReport]] = reported(plan, owners, requested, limit)
    def fix(requested: Vector[Rule.Name])(using
        Granted.LibraryWrite,
        Granted.ResearchWrite,
        Granted.CatalogueWrite
    ): Either[Problems, Fixed] = fixed(plan, owners, requested)

  final class InMemory private[LintService] (plan: CheckPlan, owners: Vector[Checks]) extends LintService:
    def rules: Vector[Rule.Name] = plan.rules
    def unserved: Vector[Rule.Name] = plan.unserved
    def report(requested: Vector[Rule.Name], limit: LintReport.Limit)(using
        Granted.LibraryRead,
        Granted.ResearchRead,
        Granted.CatalogueRead,
        Granted.MediaRead
    ): Either[Problems, Vector[LintReport]] = reported(plan, owners, requested, limit)
    def fix(requested: Vector[Rule.Name])(using
        Granted.LibraryWrite,
        Granted.ResearchWrite,
        Granted.CatalogueWrite
    ): Either[Problems, Fixed] = fixed(plan, owners, requested)

  private def reported(plan: CheckPlan, owners: Vector[Checks], requested: Vector[Rule.Name], limit: LintReport.Limit)(
      using
      Granted.LibraryRead,
      Granted.ResearchRead,
      Granted.CatalogueRead,
      Granted.MediaRead
  ): Either[Problems, Vector[LintReport]] =
    for
      chosen <- plan.reports(requested)
      found <- owners.foldLeft[Either[Problems, Vector[LintReport]]](Right(Vector.empty)) { (done, checks) =>
        done.flatMap { reports =>
          val mine = chosen.filter(_.owner == checks.owner).map(_.rule.name)
          if mine.isEmpty then Right(reports) else checks.report(mine, limit).map(reports ++ _)
        }
      }
      ordered <- chosen.foldLeft[Either[Problems, Vector[LintReport]]](Right(Vector.empty)) { (done, owned) =>
        done.flatMap(reports =>
          found
            .filter(_.rule == owned.rule.name)
            .headOption
            .toRight(NonEmptyVector.one(CheckPlan.Problem.Unanswered(owned.rule.name)))
            .map(reports :+ _)
        )
      }
    yield ordered

  private def fixed(plan: CheckPlan, owners: Vector[Checks], requested: Vector[Rule.Name])(using
      Granted.LibraryWrite,
      Granted.ResearchWrite,
      Granted.CatalogueWrite
  ): Either[Problems, Fixed] =
    plan.fixes(requested).flatMap { chosen =>
      chosen.foldLeft[Either[Problems, Fixed]](Right(Fixed.none)) { (done, owned) =>
        owners.foldLeft(done) { (sofar, checks) =>
          sofar.flatMap(fixes =>
            if checks.owner == owned.owner then checks.fix(owned.rule.name).map(fixes.and) else Right(fixes)
          )
        }
      }
    }
