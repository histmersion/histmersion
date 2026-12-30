package com.histmersion
package util.data.diagnostics

import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import util.data.registry.{Contribution, OwnedTable, Registry}
import util.database.{PhysicalStats, Schema}
import util.nonempty.NonEmptyVector

import munit.FunSuite

import java.util.concurrent.atomic.AtomicReference

final class DiagnosticsServiceSuite extends FunSuite:
  private given DummyImplicit => Granted.SettingsRead = Granted.SettingsRead(Principal.Local)

  private val library = Contribution.Owner("library")
  private val catalogue = Contribution.Owner("catalogue")
  private val media = Contribution.Owner("media")
  private val jobs = Contribution.Owner("util.jobs")

  private val registry: Registry = Registry
    .from(
      Vector(
        Contribution(
          catalogue,
          Vector.empty,
          tables = Vector(OwnedTable.carried(Schema.Table("places")), OwnedTable.carried(Schema.Table("events"))),
          figures = Vector(Figure.Noun("events"), Figure.Noun("places"))
        ),
        Contribution(media, Vector.empty, tables = Vector(OwnedTable.carried(Schema.Table("assets")))),
        Contribution(
          library,
          Vector.empty,
          tables = Vector(OwnedTable.carried(Schema.Table("sources"))),
          figures = Vector(Figure.Noun("sources"), Figure.Noun("findings"))
        ),
        Contribution(
          jobs,
          Vector.empty,
          tables = Vector(OwnedTable.carried(Schema.Table("jobs"))),
          figures = Vector(Figure.Noun("queued")),
          figuresScope = Figure.Scope.Jobs
        )
      )
    )
    .getOrElse(fail("registration refused"))

  private def port(serving: Contribution.Owner, answer: Either[Problems, Vector[Figure]]): Figures = new Figures:
    def owner: Contribution.Owner = serving
    def counted(): Either[Problems, Vector[Figure]] = answer

  private val libraryCounts = port(
    library,
    Right(Vector(Figure(Figure.Noun("sources"), Figure.Count(4L)), Figure(Figure.Noun("findings"), Figure.Count(5L))))
  )
  private val catalogueCounts = port(
    catalogue,
    Right(Vector(Figure(Figure.Noun("events"), Figure.Count(1L)), Figure(Figure.Noun("places"), Figure.Count(1L))))
  )

  private val tables: Vector[PhysicalStats.Table] = Vector(
    PhysicalStats.Table(Schema.Table("spatial_ref_sys"), Schema.Bytes(7000L)),
    PhysicalStats.Table(Schema.Table("places"), Schema.Bytes(300L)),
    PhysicalStats.Table(Schema.Table("sources"), Schema.Bytes(300L)),
    PhysicalStats.Table(Schema.Table("zz_scratch"), Schema.Bytes(900L)),
    PhysicalStats.Table(Schema.Table("events"), Schema.Bytes(100L)),
    PhysicalStats.Table(Schema.Table("assets"), Schema.Bytes(50L))
  )
  private val database = PhysicalStats.Database(PhysicalStats.Name("histmersion_test"), Schema.Bytes(9000L))

  private def both(owners: Vector[Figures]): Vector[DiagnosticsService] =
    Vector(
      DiagnosticsService(registry, owners, PhysicalStats.Fixed(Right(database), Right(tables))),
      DiagnosticsService.memory(registry, owners, AtomicReference(DiagnosticsService.Physical(Some(database), tables)))
    ).map(_.fold(problems => fail(problems.toString), identity))

  test("figures come in the registry's owner order with each owner's declared nouns, on both twins"):
    both(Vector(libraryCounts, catalogueCounts)).foreach { service =>
      assertEquals(
        service.figures().map(_.map(_.noun)),
        Right(
          Vector(Figure.Noun("events"), Figure.Noun("places"), Figure.Noun("sources"), Figure.Noun("findings"))
        )
      )
    }

  test("the largest registered tables only, ties by name, and the limit honoured including none"):
    both(Vector(libraryCounts, catalogueCounts)).foreach { service =>
      assertEquals(
        service.largest(DiagnosticsService.Limit(3)).map(_.map(_.name)),
        Right(Vector(Schema.Table("places"), Schema.Table("sources"), Schema.Table("events")))
      )
      assertEquals(service.largest(DiagnosticsService.Limit(0)), Right(Vector.empty))
      assertEquals(service.largest(DiagnosticsService.Limit(-1)), Right(Vector.empty))
      assertEquals(service.database(), Right(database))
    }

  test("each owner's tables are summed once, an owner with no measured table counting zero"):
    both(Vector(libraryCounts, catalogueCounts)).foreach { service =>
      assertEquals(
        service.owned(),
        Right(
          Vector(
            DiagnosticsService.Owned(catalogue, Schema.Bytes(400L)),
            DiagnosticsService.Owned(media, Schema.Bytes(50L)),
            DiagnosticsService.Owned(library, Schema.Bytes(300L)),
            DiagnosticsService.Owned(jobs, Schema.Bytes(0L))
          )
        )
      )
    }

  test("an owner answering other nouns than it declared is refused, as is a failing owner"):
    val renamed = port(library, Right(Vector(Figure(Figure.Noun("sources"), Figure.Count(4L)))))
    both(Vector(renamed, catalogueCounts)).foreach { service =>
      assertEquals(
        service.figures().left.toOption.map(_.head),
        Some(
          DiagnosticsService.Problem.Mismatch(
            owner = library,
            declared = Vector(Figure.Noun("sources"), Figure.Noun("findings")),
            counted = Vector(Figure.Noun("sources"))
          )
        )
      )
    }
    val failing = port(library, Left(NonEmptyVector.one(DiagnosticsService.Problem.Unmeasured)))
    both(Vector(failing, catalogueCounts)).foreach { service =>
      assertEquals(service.figures().left.toOption.map(_.head), Some(DiagnosticsService.Problem.Unmeasured))
    }

  test("ports must cover exactly the owners that declare corpus figures"):
    def refused(owners: Vector[Figures]): Vector[DiagnosticsService.Problem] =
      DiagnosticsService(registry, owners, PhysicalStats.Fixed(Right(database), Right(tables))).left.toOption.toVector
        .flatMap(_.toVector)
        .collect { case problem: DiagnosticsService.Problem => problem }
    assertEquals(refused(Vector(libraryCounts)), Vector(DiagnosticsService.Problem.Unserved(catalogue)))
    assertEquals(
      refused(Vector(libraryCounts, catalogueCounts, port(media, Right(Vector.empty)))),
      Vector(DiagnosticsService.Problem.Undeclared(media))
    )
    assertEquals(
      refused(Vector(libraryCounts, catalogueCounts, libraryCounts)),
      Vector(DiagnosticsService.Problem.Duplicate(library))
    )
    assertEquals(
      refused(Vector(libraryCounts, catalogueCounts, port(Contribution.Owner("elsewhere"), Right(Vector.empty)))),
      Vector(DiagnosticsService.Problem.Unregistered(Contribution.Owner("elsewhere")))
    )

  test("the in-memory twin without a measured database says so, and an unreadable catalogue is a problem"):
    val unmeasured = DiagnosticsService
      .memory(registry, Vector(libraryCounts, catalogueCounts), AtomicReference(DiagnosticsService.Physical.unmeasured))
      .fold(problems => fail(problems.toString), identity)
    assertEquals(unmeasured.database().left.toOption.map(_.head), Some(DiagnosticsService.Problem.Unmeasured))
    assertEquals(unmeasured.largest(DiagnosticsService.Limit(5)), Right(Vector.empty))
    val unreadable = DiagnosticsService(
      registry,
      Vector(libraryCounts, catalogueCounts),
      PhysicalStats.Fixed(Right(database), Left(NonEmptyVector.one(DiagnosticsService.Problem.Unmeasured)))
    ).fold(problems => fail(problems.toString), identity)
    assert(unreadable.largest(DiagnosticsService.Limit(5)).isLeft)
    assert(unreadable.owned().isLeft)
