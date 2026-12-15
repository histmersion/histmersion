package com.histmersion
package domain.catalogue.periods

import domain.catalogue.stored.exchange.PeriodLine
import domain.kernel.creator.Creator
import domain.kernel.database.ReadTx
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.time.{Period, Year}
import util.data.exchange.{Bundle, Span}
import util.database.{Instance, SharedState, TestDatabase}
import util.identity.{Origin, Record}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneId, ZoneOffset}
import java.util.UUID
import java.util.concurrent.atomic.{AtomicLong, AtomicReference}

final class PeriodExchangeSuite extends FunSuite:
  private enum Twin:
    case Memory, Postgres

    def label: String = this match
      case Memory   => "memory"
      case Postgres => "postgres"

  final private case class World(
      service: PeriodService,
      exchange: PeriodExchange,
      read: [A] => (ReadTx ?=> Either[Problems, A]) => Either[Problems, A],
      clock: AtomicReference[Instant]
  )

  private def withWorld[A](twin: Twin)(use: World => A): A =
    val moment = AtomicReference(Instant.parse("2026-01-02T03:04:05Z"))
    val clock = new Clock:
      def instant(): Instant = moment.get()
      def getZone(): ZoneId = ZoneOffset.UTC
      override def withZone(zone: ZoneId): Clock = Clock.fixed(instant(), zone)
    val ordinal = AtomicLong(0L)
    val ids = new IdSource:
      def next[E](): Id[E] =
        Id.v7[E](clock.instant().plusMillis(ordinal.incrementAndGet()), Id.Random(high = 1L, low = 2L))
    val site = PeriodService.Site(
      clock,
      Some(PeriodService.Site.Identity(ids, Id.of[Origin](UUID.fromString("00000000-0000-7000-8000-000000000001"))))
    )
    twin match
      case Twin.Memory =>
        val state = SharedState(PeriodService.State(Vector.empty, Map.empty))
        use(
          World(
            PeriodService.InMemory(state, Some(site)),
            PeriodExchange.InMemory(state),
            [B] => (work: ReadTx ?=> Either[Problems, B]) => work(using new ReadTx {}),
            moment
          )
        )
      case Twin.Postgres =>
        TestDatabase.scratch("m8_period_exchange", collation = TestDatabase.Collation.Linguistic) { settings =>
          TestDatabase.opened(settings, Instance.Holder("period-exchange")) { database =>
            val _ = database.migrate().fold(problems => fail(problems.toString), identity)
            use(
              World(
                PeriodService(database.transactor, PostgresPeriodRepository(), site),
                PeriodExchange(PostgresPeriodExchange()),
                [B] => (work: ReadTx ?=> Either[Problems, B]) => database.transactor.snapshot(work),
                moment
              )
            )
          }
        }

  private def period(id: HistoricalPeriod.Id, label: HistoricalPeriod.Label): HistoricalPeriod =
    HistoricalPeriod(
      id,
      label,
      Some(HistoricalPeriod.Authority("fixture")),
      Period.from(start = Year(-1600L), end = Year(-1100L)).toOption.get,
      Some(HistoricalPeriod.Region("Anatolia")),
      None,
      None
    )

  Twin.values.foreach { twin =>
    test(s"${twin.label}: local period records preserve identity, creator, strict scopes and ordered pages"):
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Creator = Creator.Unattributed(Creator.Surface.Rest)
      withWorld(twin) { world =>
        val seed = period(HistoricalPeriod.Id("seed"), HistoricalPeriod.Label("Seed"))
        val first = period(HistoricalPeriod.Id("z_first"), HistoricalPeriod.Label("𐐀"))
        val second = period(HistoricalPeriod.Id("a_second"), HistoricalPeriod.Label("\uE000"))
        assert(world.service.write(Vector(seed), Dataset.Seed).isRight)
        assert(world.service.write(Vector(first, second), Dataset.Local).isRight)
        assertEquals(
          world.read(world.exchange.candidates).map(_.map(value => value.period.id -> value.dataset)),
          Right(Vector(second.id -> Dataset.Local, seed.id -> Dataset.Seed, first.id -> Dataset.Local))
        )
        assertEquals(
          world.service.search(PeriodSearch(None, None, from = None, to = None)).map(_.map(_.id)),
          Right(Vector(seed.id, second.id, first.id))
        )
        def records(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize): Vector[StoredPeriod] =
          world.read(world.exchange.records(scope, after, size)).fold(problems => fail(problems.toString), identity)
        val whole = records(Bundle.Scope(None), None, Bundle.PageSize(10))
        assertEquals(whole.map(_.period), Vector(first, second))
        assert(whole.forall(_.mark.exists(_.creator == summon[Creator])))
        val line = PeriodLine.of(whole.head).fold(problems => fail(problems.toString), identity)
        assertEquals(readFromString[PeriodLine](writeToString(line)).model(Bundle.File.Lines(1)), Right(whole.head))
        val firstPage = records(Bundle.Scope(None), None, Bundle.PageSize(1))
        val secondPage = records(Bundle.Scope(None), firstPage.head.mark.map(_.uid), Bundle.PageSize(1))
        assertEquals(firstPage ++ secondPage, whole)
        val cutoff = whole.flatMap(_.mark.map(_.updated)).max
        assertEquals(records(Bundle.Scope(Some(cutoff)), None, Bundle.PageSize(10)), Vector.empty)
        val _ = world.clock.updateAndGet(_.plusSeconds(1L))
        val changed = first.modify(_.label).setTo(HistoricalPeriod.Label("Changed"))
        val other = Creator.Unattributed(Creator.Surface.Cli)
        assert(world.service.write(Vector(changed), Dataset.Local)(using other).isRight)
        val since = records(Bundle.Scope(Some(cutoff)), None, Bundle.PageSize(10))
        assertEquals(since.map(_.period), Vector(changed))
        assertEquals(since.head.mark.map(_.uid), whole.head.mark.map(_.uid))
        assertEquals(since.head.mark.map(_.origin), whole.head.mark.map(_.origin))
        assertEquals(since.head.mark.map(_.creator), whole.head.mark.map(_.creator))
        val open = second.modify(_.period).setTo(Span.from(start = None, end = Some(Year(-1100L))).toOption.get)
        assert(world.service.write(Vector(open), Dataset.Local).isRight)
        val openRecords = records(Bundle.Scope(None), None, Bundle.PageSize(10))
        val reread = openRecords.find(_.period.id == second.id).get
        assertEquals(reread.period, open)
        assertEquals(
          world.service.search(PeriodSearch(None, None, from = None, to = None)).map(_.head.id),
          Right(second.id)
        )
        val openLine = PeriodLine.of(reread).fold(problems => fail(problems.toString), identity)
        assertEquals(openLine.model(Bundle.File.Lines(1)), Right(reread))
        val unbounded = open.modify(_.period).setTo(Span.from(start = None, end = None).toOption.get)
        assert(world.service.write(Vector(unbounded), Dataset.Local).isRight)
        assertEquals(
          records(Bundle.Scope(None), None, Bundle.PageSize(10)).find(_.period.id == second.id).map(_.period),
          Some(unbounded)
        )
      }
  }
