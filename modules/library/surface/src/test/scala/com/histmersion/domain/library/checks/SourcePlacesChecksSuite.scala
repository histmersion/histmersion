package com.histmersion
package domain.library.checks

import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.search.{SourcePlaces, SourcePlacesService}
import util.data.checks.{Fixed, LintReport, Rule}
import util.database.{SharedState, Writes}

import munit.FunSuite

final class SourcePlacesChecksSuite extends FunSuite:
  final private class Drifting(found: Vector[SourcePlaces.Drift]) extends SourcePlacesService:
    private val state: SharedState[Vector[SourcePlaces.Drift]] = SharedState(found)

    def drift: Either[Problems, Vector[SourcePlaces.Drift]] = Right(state.get())

    def rebuild(using Granted.LibraryRepair): Either[Problems, SourcePlaces.Rebuilt] =
      state.set(Vector.empty)
      Right(SourcePlaces.Rebuilt(SourcePlaces.Count(7)))

    def restored(using Granted.SettingsWrite, Writes.Quiet): Either[Problems, SourcePlaces.Rebuilt] =
      Right(SourcePlaces.Rebuilt(SourcePlaces.Count(7)))

  private def drift: SourcePlaces.Drift =
    SourcePlaces.Drift(Citekey("zq_tell1990"), SourcePlaces.Count(2), SourcePlaces.Count(1), SourcePlaces.Count(3))

  test("each drifted source is one item naming what is missing, stale and miscounted"):
    val checks = SourcePlacesChecks(Drifting(Vector(drift)))
    val report = checks.report(Vector(SourcePlacesChecks.rule), LintReport.Limit(10))
    assertEquals(report.map(_.map(_.count)), Right(Vector(LintReport.Count(1))))
    assertEquals(
      report.map(_.flatMap(_.items)),
      Right(
        Vector(
          LintReport.Item(
            LintReport.Target("zq_tell1990"),
            LintReport.Detail("2 place(s) missing, 1 stale, 3 label count(s) off")
          )
        )
      )
    )
    assertEquals(checks.report(Vector(Rule.Name("stale-chunks")), LintReport.Limit(10)), Right(Vector.empty))

  test("the fix rebuilds only when something drifted, and only for its own rule, on lint.fix alone"):
    given Granted.LintFix = Granted.LintFix(Principal.Local)
    val drifting = Drifting(Vector(drift))
    val checks = SourcePlacesChecks(drifting)
    assertEquals(checks.fix(Rule.Name("stale-chunks")), Right(Fixed.none))
    assertEquals(
      checks.fix(SourcePlacesChecks.rule).map(_.applied),
      Right(Vector(Fixed.Line("source-places: rebuilt 7 source-place link(s)")))
    )
    assertEquals(drifting.drift, Right(Vector.empty))
    assertEquals(checks.fix(SourcePlacesChecks.rule), Right(Fixed.none))
