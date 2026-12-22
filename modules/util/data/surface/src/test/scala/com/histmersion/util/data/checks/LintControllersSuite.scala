package com.histmersion
package util.data.checks

import api.data.checks.Lint
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import util.data.registry.{Contribution, Registry}
import util.runtime.Live

import munit.FunSuite

import java.util.concurrent.atomic.AtomicReference

final class LintControllersSuite extends FunSuite:
  private def owner: Contribution.Owner = Contribution.Owner("library")

  private def registry: Registry =
    Registry
      .from(
        Vector(
          Contribution(
            owner,
            Vector.empty,
            checks = Vector(
              Rule(Rule.Name("dangling"), Some(Rule.Fix(Rule.Rank(10), Rule.Selection.EveryFix)), Rule.Order(0)),
              Rule(Rule.Name("unplaced"), Some(Rule.Fix(Rule.Rank(20), Rule.Selection.WhenNamed)), Rule.Order(1))
            )
          )
        )
      )
      .getOrElse(fail("the registry refused the fixture"))

  final private class Recording(calls: AtomicReference[Vector[String]]) extends Checks:
    def owner: Contribution.Owner = LintControllersSuite.this.owner
    def served: Vector[Rule.Name] = Vector(Rule.Name("dangling"), Rule.Name("unplaced"))
    def report(rules: Vector[Rule.Name], limit: LintReport.Limit)(using
        Granted.LibraryRead,
        Granted.ResearchRead,
        Granted.CatalogueRead,
        Granted.MediaRead
    ): Either[Problems, Vector[LintReport]] =
      val _ = calls.updateAndGet(_ :+ s"report ${rules.mkString(",")}")
      Right(rules.map { rule =>
        LintReport.listed(
          rule,
          LintReport.Description("about the rule"),
          Vector(
            LintReport.Item(LintReport.Target("first"), LintReport.Detail("one")),
            LintReport.Item(LintReport.Target("second"), LintReport.Detail("two"))
          ),
          limit
        )
      })
    def fix(rule: Rule.Name)(using
        Granted.LibraryWrite,
        Granted.ResearchWrite,
        Granted.CatalogueWrite
    ): Either[Problems, Fixed] =
      val _ = calls.updateAndGet(_ :+ s"fix $rule")
      Right(Fixed(Vector(Fixed.Line("fixed")), Vector.empty))

  private def controllers(calls: AtomicReference[Vector[String]]): LintControllers =
    LintControllers(
      LintService.memory(registry, Vector(Recording(calls))).getOrElse(fail("the owner does not match")),
      Live.fixed(LintReport.Limit(1))
    )

  private def reading[A](
      work: (Granted.LibraryRead, Granted.ResearchRead, Granted.CatalogueRead, Granted.MediaRead) ?=> A
  ): A =
    work(using
      Granted.LibraryRead(Principal.Local),
      Granted.ResearchRead(Principal.Local),
      Granted.CatalogueRead(Principal.Local),
      Granted.MediaRead(Principal.Local)
    )

  private def writing[A](work: (Granted.LibraryWrite, Granted.ResearchWrite, Granted.CatalogueWrite) ?=> A): A =
    work(using
      Granted.LibraryWrite(Principal.Local),
      Granted.ResearchWrite(Principal.Local),
      Granted.CatalogueWrite(Principal.Local)
    )

  test("a report asks only the named rules and lists their items up to the configured limit"):
    val calls = AtomicReference(Vector.empty[String])
    val answered = reading(controllers(calls).report(Vector(Lint.Name("unplaced"))))
    assertEquals(calls.get(), Vector("report unplaced"))
    assertEquals(answered.map(_.rules.map(_.rule)), Right(Vector(Lint.Name("unplaced"))))
    assertEquals(answered.map(_.rules.map(_.items.size)), Right(Vector(1)))

  test("a fix runs the every-call fixes and the named ones it is asked for, not the others"):
    val asked = AtomicReference(Vector.empty[String])
    val _ = writing(controllers(asked).fix(Vector(Lint.Name("unplaced"))))
    assertEquals(asked.get(), Vector("fix dangling", "fix unplaced"))
    val plain = AtomicReference(Vector.empty[String])
    val _ = writing(controllers(plain).fix(Vector.empty))
    assertEquals(plain.get(), Vector("fix dangling"))
