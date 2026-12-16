package com.histmersion
package domain.catalogue.exchange

import domain.catalogue.periods.{
  Dataset,
  HistoricalPeriod,
  PeriodExchange,
  PeriodService,
  PostgresPeriodExchange,
  StoredPeriod
}
import domain.catalogue.places.{CatalogueState, Place, PlaceExchange, PostgresPlaceExchange}
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import util.data.exchange.{Bundle, Carried, Span}
import util.database.{Instance, SharedState, TestDatabase}
import util.database.Sql.rows
import util.identity.{Origin, Record}

import com.augustnagro.magnum.sql
import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.UUID

final class CarriedCatalogueContractSuite extends FunSuite:
  private enum Twin:
    case Memory, Postgres

    def label: String = this match
      case Memory   => "memory"
      case Postgres => "postgres"

  final private case class World(
      places: PlaceExchange,
      periods: PeriodExchange,
      read: [A] => (ReadTx ?=> Either[Problems, A]) => Either[Problems, A],
      write: [A] => (WriteTx ?=> Either[Problems, A]) => Either[Problems, A]
  )

  private def withWorld[A](twin: Twin)(use: World => A): A = twin match
    case Twin.Memory =>
      use(
        World(
          PlaceExchange.InMemory(SharedState(CatalogueState.empty)),
          PeriodExchange.InMemory(SharedState(PeriodService.State(Vector.empty, Map.empty))),
          [B] => (work: ReadTx ?=> Either[Problems, B]) => work(using new ReadTx {}),
          [B] => (work: WriteTx ?=> Either[Problems, B]) => work(using new WriteTx {})
        )
      )
    case Twin.Postgres =>
      TestDatabase.scratch("m8_carried_catalogue") { settings =>
        TestDatabase.opened(settings, Instance.Holder("carried-catalogue")) { database =>
          val _ = database.migrate().fold(problems => fail(problems.toString), identity)
          use(
            World(
              PlaceExchange(PostgresPlaceExchange()),
              PeriodExchange(PostgresPeriodExchange()),
              [B] => (work: ReadTx ?=> Either[Problems, B]) => database.transactor.snapshot(work),
              [B] =>
                (work: WriteTx ?=> Either[Problems, B]) =>
                  database.transactor.write {
                    sql"SELECT set_config('histmersion.importing', 'on', true)".query[String].rows match
                      case Left(problems) => Left(problems)
                      case Right(_)       => work
                  }
            )
          )
        }
      }

  private val at = Bundle.Time.now(Clock.fixed(Instant.parse("2026-01-02T03:04:05Z"), ZoneOffset.UTC))
  private val later = Bundle.Time.now(Clock.fixed(Instant.parse("2026-01-03T03:04:05Z"), ZoneOffset.UTC))
  private val creator = Creator.Unattributed(Creator.Surface.Rest)
  private def mark(index: Long): Carried.Mark = Carried.Mark(
    Id.of[Record](UUID(0L, index)),
    Id.of[Origin](UUID(0L, 100L)),
    at,
    creator
  )

  Twin.values.foreach { twin =>
    test(s"${twin.label}: carried places normalize null ranges and preserve relations and creators") {
      withWorld(twin) { world =>
        val child = PlaceExchange.Recorded(
          Place(
            Place.Id("child"),
            Place.Label("Child"),
            Place.Kind("site"),
            None,
            Place.Period(start = None, end = None),
            None,
            None,
            dataset = Some(Place.Dataset("local"))
          ),
          None,
          Vector(
            Place.Name(
              Place.Id("child"),
              Place.Name.Value("𐐀"),
              None,
              Place.Period(start = None, end = None),
              Place.Name.Manual(literal = false),
              Place.Name.ImportSource(""),
              Place.Name.ImportRef(""),
              None,
              None
            )
          ),
          Vector(
            Place.Relation(
              Place.Id("child"),
              Place.Id("parent"),
              Place.Relation.Kind("within"),
              Place.Period(start = Some(Year(-1600L)), end = Some(Year(-1100L)))
            )
          ),
          Vector.empty,
          Vector.empty,
          mark(1L)
        )
        val parent = child
          .modify(_.place.id)
          .setTo(Place.Id("parent"))
          .modify(_.names)
          .setTo(Vector.empty)
          .modify(_.relations)
          .setTo(Vector.empty)
          .modify(_.mark)
          .setTo(mark(2L))
        assertEquals(world.write(world.places.imported(Vector(child, parent), later)), Right(()))
        val rows = world
          .read(world.places.records(Bundle.Scope(None), None, Bundle.PageSize(10)))
          .fold(problems => fail(problems.toString), identity)
        val open = Some(Place.Period(start = None, end = None))
        assertEquals(rows, Vector(child.modify(_.period).setTo(open), parent.modify(_.period).setTo(open)))
        val changed = child
          .modify(_.mark.updated)
          .setTo(later)
          .modify(_.mark.creator)
          .setTo(Creator.Unattributed(Creator.Surface.Cli))
          .modify(_.names)
          .setTo(Vector.empty)
        assertEquals(world.write(world.places.imported(Vector(changed), later)), Right(()))
        assertEquals(
          world.read(world.places.records(Bundle.Scope(Some(at)), None, Bundle.PageSize(10))),
          Right(Vector(changed.modify(_.mark.creator).setTo(creator).modify(_.period).setTo(open)))
        )
      }
    }

    test(s"${twin.label}: carried periods resolve later parents and retain their carried clocks") {
      withWorld(twin) { world =>
        val child = StoredPeriod(
          HistoricalPeriod(
            HistoricalPeriod.Id("child"),
            HistoricalPeriod.Label("Child"),
            None,
            Span.from(start = None, end = Some(Year(-1100L))).toOption.get,
            None,
            Some(HistoricalPeriod.Id("parent")),
            None
          ),
          Dataset.Local,
          Some(mark(1L))
        )
        val parent = child
          .modify(_.period.id)
          .setTo(HistoricalPeriod.Id("parent"))
          .modify(_.period.parentId)
          .setTo(None)
          .modify(_.mark)
          .setTo(Some(mark(2L)))
        assertEquals(world.write(world.periods.imported(Vector(child, parent), later)), Right(()))
        assertEquals(
          world.read(world.periods.records(Bundle.Scope(None), None, Bundle.PageSize(10))),
          Right(Vector(child, parent))
        )
        val changed = child
          .modify(_.mark)
          .setTo(
            Some(
              mark(1L)
                .modify(_.updated)
                .setTo(later)
                .modify(_.creator)
                .setTo(Creator.Unattributed(Creator.Surface.Cli))
            )
          )
        assertEquals(world.write(world.periods.imported(Vector(changed), later)), Right(()))
        assertEquals(
          world.read(world.periods.records(Bundle.Scope(Some(at)), None, Bundle.PageSize(10))),
          Right(Vector(child.modify(_.mark).setTo(Some(mark(1L).modify(_.updated).setTo(later)))))
        )
      }
    }
  }
