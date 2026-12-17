package com.histmersion
package util.data.checks

import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.{Outcome, Problem, Problems}
import util.data.registry.{Contribution, Registry}
import util.nonempty.NonEmptyVector

import munit.FunSuite

import java.util.concurrent.atomic.AtomicReference

final class LintServiceSuite extends FunSuite:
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

  private def alpha: Contribution.Owner = Contribution.Owner("alpha")
  private def beta: Contribution.Owner = Contribution.Owner("beta")

  private def every(rank: Int): Option[Rule.Fix] = Some(Rule.Fix(ranked(rank), Rule.Selection.EveryFix))
  private def named(rank: Int): Option[Rule.Fix] = Some(Rule.Fix(ranked(rank), Rule.Selection.WhenNamed))

  private def ranked(rank: Int): Rule.Rank = rank match
    case 10 => Rule.Rank(10)
    case 20 => Rule.Rank(20)
    case _  => Rule.Rank(30)

  private def registry: Registry =
    Registry
      .from(
        Vector(
          Contribution(
            alpha,
            Vector.empty,
            checks = Vector(
              Rule(Rule.Name("a1"), every(10), Rule.Order(2)),
              Rule(Rule.Name("a2"), named(30), Rule.Order(0))
            )
          ),
          Contribution(
            beta,
            Vector.empty,
            checks = Vector(
              Rule(Rule.Name("b1"), named(20), Rule.Order(1)),
              Rule(Rule.Name("b2"), None, Rule.Order(3))
            )
          )
        )
      )
      .getOrElse(fail("the registry refused the fixture"))

  final private class Owner(
      val owner: Contribution.Owner,
      val served: Vector[Rule.Name],
      calls: AtomicReference[Vector[String]],
      failing: Option[Rule.Name] = None,
      answering: Option[Rule.Name] = None
  ) extends Checks:
    def report(rules: Vector[Rule.Name], limit: LintReport.Limit)(using
        Granted.LibraryRead,
        Granted.ResearchRead,
        Granted.CatalogueRead,
        Granted.MediaRead
    ): Either[Problems, Vector[LintReport]] =
      val _ = calls.updateAndGet(_ :+ s"report ${rules.mkString(",")}")
      Right(rules.map { rule =>
        LintReport.listed(
          answering.getOrElse(rule),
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
      if failing.contains(rule) then Left(NonEmptyVector.one(Broken))
      else
        Right(
          Fixed(
            Vector(Fixed.Line("fixed")),
            Vector(Fixed.Tally(Fixed.Counter.EdgesResolved, Fixed.Count(2)))
          )
        )

  private object Broken extends Problem:
    def outcome: Outcome = Outcome.Fault

  private def owners(calls: AtomicReference[Vector[String]]): Vector[Checks] = Vector(
    Owner(alpha, Vector(Rule.Name("a1"), Rule.Name("a2")), calls),
    Owner(beta, Vector(Rule.Name("b1")), calls)
  )

  private def service(calls: AtomicReference[Vector[String]]): LintService =
    LintService.memory(registry, owners(calls)).getOrElse(fail("the owners do not match the registry"))

  private def names(reports: Either[Problems, Vector[LintReport]]): Either[Problems, Vector[Rule.Name]] =
    reports.map(_.map(_.rule))

  test("the rules are listed in the registered report order across owners; unserved ones are named"):
    val checks = service(AtomicReference(Vector.empty))
    assertEquals(checks.rules, Vector(Rule.Name("a2"), Rule.Name("b1"), Rule.Name("a1"), Rule.Name("b2")))
    assertEquals(checks.unserved, Vector(Rule.Name("b2")))

  test("the default report covers every served rule in order, counting every item and listing up to the limit"):
    val calls = AtomicReference(Vector.empty[String])
    val reports = reading(service(calls).report(Vector.empty, LintReport.Limit(1))).fold(_ => Vector.empty, identity)
    assertEquals(reports.map(_.rule), Vector(Rule.Name("a2"), Rule.Name("b1"), Rule.Name("a1")))
    assertEquals(reports.map(_.count), Vector.fill(3)(LintReport.Count(2)))
    assertEquals(reports.map(_.items.size), Vector(1, 1, 1))
    assertEquals(calls.get(), Vector("report a2,a1", "report b1"))

  test("requested rules come in the order asked, deduplicated, ignoring case and surrounding blanks"):
    val checks = service(AtomicReference(Vector.empty))
    assertEquals(
      names(reading(checks.report(Vector(Rule.Name(" B1 "), Rule.Name("a2"), Rule.Name("b1")), LintReport.Limit(5)))),
      Right(Vector(Rule.Name("b1"), Rule.Name("a2")))
    )
    assertEquals(
      names(reading(checks.report(Vector(Rule.Name("  "), Rule.Name("")), LintReport.Limit(5)))),
      Right(Vector(Rule.Name("a2"), Rule.Name("b1"), Rule.Name("a1")))
    )

  test("an unknown rule is refused with every unknown name and the known ones; an unserved one is unavailable"):
    val checks = service(AtomicReference(Vector.empty))
    assertEquals(
      names(reading(checks.report(Vector(Rule.Name(" zz "), Rule.Name("a1"), Rule.Name("Yy")), LintReport.Limit(5)))),
      Left(
        NonEmptyVector.one(
          CheckPlan.Problem.Unknown(asked = Vector(Rule.Name("zz"), Rule.Name("Yy")), known = checks.rules)
        )
      )
    )
    assertEquals(
      names(reading(checks.report(Vector(Rule.Name("b2")), LintReport.Limit(5)))),
      Left(NonEmptyVector.one(CheckPlan.Problem.Unserved(Vector(Rule.Name("b2")))))
    )

  test("the safe fixes run every-call fixes always and named ones on request, by rank across owners"):
    val calls = AtomicReference(Vector.empty[String])
    val checks = service(calls)
    assertEquals(writing(checks.fix(Vector.empty)).map(_.applied.size), Right(1))
    assertEquals(writing(checks.fix(Vector(Rule.Name("unknown"), Rule.Name("a1")))).map(_.applied.size), Right(1))
    assertEquals(writing(checks.fix(Vector(Rule.Name(" A2"), Rule.Name("b1")))).map(_.applied.size), Right(3))
    assertEquals(
      calls.get(),
      Vector("fix a1", "fix a1", "fix a1", "fix b1", "fix a2")
    )

  test("a failing fix stops the later ones and reports its problem"):
    val calls = AtomicReference(Vector.empty[String])
    val failing = LintService
      .memory(
        registry,
        Vector(
          Owner(alpha, Vector(Rule.Name("a1"), Rule.Name("a2")), calls),
          Owner(beta, Vector(Rule.Name("b1")), calls, failing = Some(Rule.Name("b1")))
        )
      )
      .getOrElse(fail("the owners do not match the registry"))
    assertEquals(
      writing(failing.fix(Vector(Rule.Name("a2"), Rule.Name("b1")))).map(_.applied),
      Left(NonEmptyVector.one(Broken))
    )
    assertEquals(calls.get(), Vector("fix a1", "fix b1"))

  test("an owner serving a rule it did not register is refused when the service is built"):
    val calls = AtomicReference(Vector.empty[String])
    assertEquals(
      LintService.memory(registry, Vector(Owner(beta, Vector(Rule.Name("a1")), calls))).map(_.rules),
      Left(NonEmptyVector.one(CheckPlan.Problem.Unregistered(beta, Rule.Name("a1"))))
    )

  test("an owner that answers another rule than the one asked is a fault, not a silent gap"):
    val calls = AtomicReference(Vector.empty[String])
    val wrong = LintService
      .memory(registry, Vector(Owner(beta, Vector(Rule.Name("b1")), calls, answering = Some(Rule.Name("a1")))))
      .getOrElse(fail("the owners do not match the registry"))
    assertEquals(
      names(reading(wrong.report(Vector(Rule.Name("b1")), LintReport.Limit(5)))),
      Left(NonEmptyVector.one(CheckPlan.Problem.Unanswered(Rule.Name("b1"))))
    )

  test("the fix result's totals add the tallies of one counter only"):
    val fixed = Fixed.none
      .and(Fixed(Vector(Fixed.Line("a")), Vector(Fixed.Tally(Fixed.Counter.Remaining, Fixed.Count(3)))))
      .and(Fixed(Vector(Fixed.Line("b")), Vector(Fixed.Tally(Fixed.Counter.Remaining, Fixed.Count(4)))))
    assertEquals(fixed.applied, Vector(Fixed.Line("a"), Fixed.Line("b")))
    assertEquals(fixed.total(Fixed.Counter.Remaining), Fixed.Count(7))
    assertEquals(fixed.total(Fixed.Counter.PlacesMerged), Fixed.Count(0))
