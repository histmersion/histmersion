package com.histmersion
package domain.catalogue.periods

import api.catalogue.periods.{HistoricalPeriod as WirePeriod, PeriodsOperations}
import api.kernel.time.Year as WireYear
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.{Principal, User}
import domain.kernel.problem.Outcome
import domain.kernel.time.Year
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.database.SharedState

import munit.FunSuite

import java.time.Instant

final class PeriodsHandlersSuite extends FunSuite:
  private val bounds: PeriodoDataset.Bounds =
    PeriodoDataset.Bounds(minYear = Year(-3000000L), maxYear = Year(2100L))

  private val person = Principal.Person(Id.v7[User](Instant.EPOCH, Id.Random(high = 1L, low = 2L)))

  private val everyone = new Authorizer.Policy:
    def permits(principal: Principal): Set[Grant.Name] =
      Set(Grant.CatalogueRead.name, Grant.CatalogueWrite.name)

  private val readers = new Authorizer.Policy:
    def permits(principal: Principal): Set[Grant.Name] = Set(Grant.CatalogueRead.name)

  private val nobody = new Authorizer.Policy:
    def permits(principal: Principal): Set[Grant.Name] = Set.empty

  private def document: PeriodsOperations.DatasetBody = PeriodsOperations.DatasetBody(
    """{"authorities":{"p0test":{"source":{"title":"Test authority","yearPublished":"2020"},"periods":{"p0testroot":{"label":"All of it","start":{"in":{"year":"-3000"}},"stop":{"in":{"year":"-500"}}},"p0test1":{"label":"Old Kingdom","start":{"in":{"year":"-2700"}},"stop":{"in":{"year":"-2200"}},"spatialCoverageDescription":"Egypt","broader":"p0testroot"}}}},"histmersion":{"presets":{"p0test1":"egypt"},"parents":{"p0test1":"p0testroot"},"version":3}}"""
  )

  private def handlers(policy: Authorizer.Policy): PeriodsHandlers =
    val service = PeriodService.InMemory(SharedState(PeriodService.State(Vector.empty, Map.empty)))
    PeriodsHandlers(
      PeriodsControllers(
        periods = service,
        sources = PeriodsSources(
          seedDocument = () => Right(document),
          download = _ => Right(document),
          collections = Vector(PeriodsOperations.Collection("p0test"))
        ),
        bounds = bounds
      ),
      Authorizer(policy)
    )

  test("seed imports the bundled dataset and reports its counts"):
    val answer = handlers(everyone).answer(PeriodsOperations.Seed, None, person)
    assert(answer.isRight, answer.toString)
    val result = answer.toOption.get
    assertEquals(result.periods.shown, "2")
    assertEquals(result.presets.shown, "1")
    assertEquals(result.skippedCount.shown, "0")

  test("search finds the imported period by label and region, and show answers its detail"):
    val tested = handlers(everyone)
    assert(tested.answer(PeriodsOperations.Seed, None, person).isRight)
    val found = tested.answer(
      PeriodsOperations.Search,
      (Some(PeriodsOperations.Query("old")), Some(PeriodsOperations.Region("egypt")), None, None),
      person
    )
    assert(found.isRight, found.toString)
    assertEquals(found.toOption.get.map(_.id.shown), Vector("p0test1"))
    val shown = tested.answer(PeriodsOperations.Show, WirePeriod.Id("p0test1"), person)
    assert(shown.isRight, shown.toString)
    val detail = shown.toOption.get
    assertEquals(detail.period.id.shown, "p0test1")
    assertEquals(detail.parent.map(_.id.shown), Some("p0testroot"))
    assertEquals(detail.period.period.start.shown, "-2701")
    assertEquals(detail.period.period.end.shown, "-2201")

  test("search keeps only the periods that overlap the asked years"):
    val tested = handlers(everyone)
    assert(tested.answer(PeriodsOperations.Seed, None, person).isRight)
    def found(from: Option[WireYear], to: Option[WireYear]) =
      tested
        .answer(PeriodsOperations.Search, (None, Some(PeriodsOperations.Region("egypt")), from, to), person)
        .map(_.map(_.id.shown).filter(_ == "p0test1"))
    assertEquals(found(from = Some(WireYear(-2500L)), to = Some(WireYear(-2300L))), Right(Vector("p0test1")))
    assertEquals(found(from = None, to = Some(WireYear(-2800L))), Right(Vector.empty))
    assertEquals(found(from = Some(WireYear(-2100L)), to = None), Right(Vector.empty))

  test("show of an unknown id is a Missing problem"):
    val shown = handlers(everyone).answer(PeriodsOperations.Show, WirePeriod.Id("nope"), person)
    assert(shown.isLeft)
    assert(shown.left.toOption.get.exists { case HistoricalPeriod.Problem.Missing(_) => true; case _ => false })

  test("import upserts a posted dataset under the local dataset"):
    val answer = handlers(everyone).answer(
      PeriodsOperations.Import,
      (Vector.empty, None, document),
      person
    )
    assert(answer.isRight, answer.toString)
    assertEquals(answer.toOption.get.periods.shown, "2")

  test("an import after the seed rewrites the seed's periods and keeps their presets"):
    val service = PeriodService.InMemory(SharedState(PeriodService.State(Vector.empty, Map.empty)))
    val shared = PeriodsHandlers(
      PeriodsControllers(
        periods = service,
        sources = PeriodsSources(
          seedDocument = () => Right(document),
          download = _ => Right(document),
          collections = Vector(PeriodsOperations.Collection("p0test"))
        ),
        bounds = bounds
      ),
      Authorizer(everyone)
    )
    val local = PeriodsOperations.DatasetBody(
      """{"authorities":{"p0test":{"source":{"title":"Test authority","yearPublished":"2021"},"periods":{"p0test1":{"label":"Old Kingdom, revised","start":{"in":{"year":"-2650"}},"stop":{"in":{"year":"-2150"}}}}}}}"""
    )
    val seeded = shared.answer(PeriodsOperations.Seed, None, person)
    assertEquals(seeded.map(_.presets.shown), Right("1"))
    val imported = shared.answer(PeriodsOperations.Import, (Vector.empty, None, local), person)
    assertEquals(imported.map(_.presets.shown), Right("1"))
    assertEquals(imported.map(_.skippedCount.shown), Right("0"))
    given Granted.CatalogueRead = Granted.CatalogueRead(person)
    val revised = service.get(HistoricalPeriod.Id("p0test1"))
    assertEquals(revised.map(_.label), Right(HistoricalPeriod.Label("Old Kingdom, revised")))
    assertEquals(revised.map(_.preset.isDefined), Right(true))

  test("fetch refuses an unknown source"):
    val answer = handlers(everyone).answer(
      PeriodsOperations.Fetch,
      (PeriodsOperations.Source("other"), Vector.empty),
      person
    )
    assert(answer.isLeft)
    assert(
      answer.left.toOption.get.exists { case HistoricalPeriod.Problem.UnknownSource => true; case _ => false }
    )

  test("fetch of periodo downloads and imports the configured collections"):
    val answer = handlers(everyone).answer(
      PeriodsOperations.Fetch,
      (PeriodsOperations.Source.Periodo, Vector.empty),
      person
    )
    assert(answer.isRight, answer.toString)
    assertEquals(answer.toOption.get.periods.shown, "2")

  test("a reader may search but not seed"):
    val tested = handlers(readers)
    val found = tested.answer(
      PeriodsOperations.Search,
      (Some(PeriodsOperations.Query("kingdom")), None, Some(WireYear(-3000L)), Some(WireYear(-400L))),
      person
    )
    assert(found.isRight, found.toString)
    val seeded = tested.answer(PeriodsOperations.Seed, None, person)
    assert(seeded.isLeft)
    assert(seeded.left.toOption.get.exists { case Grant.Problem.NotPermitted(_, _) => true; case _ => false })

  test("a reader may not import or fetch either"):
    val tested = handlers(readers)
    val imported = tested.answer(PeriodsOperations.Import, (Vector.empty, None, document), person)
    assert(imported.isLeft)
    assert(imported.left.toOption.get.exists { case Grant.Problem.NotPermitted(_, _) => true; case _ => false })
    val fetched = tested.answer(PeriodsOperations.Fetch, (PeriodsOperations.Source.Periodo, Vector.empty), person)
    assert(fetched.isLeft)
    assert(fetched.left.toOption.get.exists { case Grant.Problem.NotPermitted(_, _) => true; case _ => false })

  test("no grants at all: search and show are refused"):
    val tested = handlers(nobody)
    val searched = tested.answer(PeriodsOperations.Search, (None, None, None, None), person)
    assert(searched.isLeft)
    assert(searched.left.toOption.get.exists { case Grant.Problem.NotPermitted(_, _) => true; case _ => false })
    val shown = tested.answer(PeriodsOperations.Show, WirePeriod.Id("p0test1"), person)
    assert(shown.isLeft)
    assert(shown.left.toOption.get.exists { case Grant.Problem.NotPermitted(_, _) => true; case _ => false })

  test("an invalid from or to bound answers NotAYear with the reason, never silently ignored"):
    val tested = handlers(everyone)
    val zero = tested.answer(PeriodsOperations.Search, (None, None, Some(WireYear(0L)), None), person)
    assert(zero.isLeft)
    assert(
      zero.left.toOption.get.exists {
        case HistoricalPeriod.Problem.NotAYear(bound, reason) =>
          bound.shown == "from" && reason.shown.contains("0") &&
          HistoricalPeriod.Problem.NotAYear(bound, reason).outcome == Outcome.Usage
        case _ => false
      }
    )
    val tooFar = tested.answer(PeriodsOperations.Search, (None, None, None, Some(WireYear(2_000_000L))), person)
    assert(tooFar.isLeft)
    assert(
      tooFar.left.toOption.get.exists {
        case HistoricalPeriod.Problem.NotAYear(bound, _) => bound.shown == "to"
        case _                                           => false
      }
    )

  test("fetch naming a collection the dump does not have answers NoCollection"):
    val answer = handlers(everyone).answer(
      PeriodsOperations.Fetch,
      (PeriodsOperations.Source.Periodo, Vector(PeriodsOperations.Collection("p0other"))),
      person
    )
    assert(answer.isLeft)
    assert(
      answer.left.toOption.get.exists {
        case HistoricalPeriod.Problem.NoCollection(collections, _) =>
          collections == Vector(HistoricalPeriod.Id.lifted("p0other"))
        case _ => false
      }
    )
