package com.histmersion
package domain.catalogue.events

import domain.catalogue.places.CatalogueState
import domain.catalogue.stored.exchange.EventLine
import domain.kernel.creator.Creator
import domain.kernel.database.ReadTx
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import util.data.exchange.{Bundle, Carried}
import util.database.{Instance, SharedState, TestDatabase}
import util.identity.{Origin, Record}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneId, ZoneOffset}
import java.util.UUID
import java.util.concurrent.atomic.{AtomicLong, AtomicReference}

final class EventExchangeSuite extends FunSuite:
  private enum Twin(val label: String):
    case Memory extends Twin("memory")
    case Postgres extends Twin("postgres")

  private def withWorld[A](twin: Twin)(
      use: (
          EventService,
          EventExchange,
          [B] => (ReadTx ?=> Either[Problems, B]) => Either[Problems, B],
          AtomicReference[Instant]
      ) => A
  ): A =
    val moment = AtomicReference(Instant.parse("2026-01-02T03:04:05Z"))
    val clock = new Clock:
      def instant(): Instant = moment.get()
      def getZone(): ZoneId = ZoneOffset.UTC
      override def withZone(zone: ZoneId): Clock = Clock.fixed(instant(), zone)
    val count = AtomicLong(0L)
    val ids = new IdSource:
      def next[E](): Id[E] =
        Id.v7[E](clock.instant().plusMillis(count.incrementAndGet()), Id.Random(high = 1L, low = 2L))
    val site = Carried.Site(clock, ids, Id.of[Origin](UUID.fromString("00000000-0000-7000-8000-000000000001")))
    val proximity =
      EventService.Proximity(
        linksKm = EventService.Tolerance.Km(1.0),
        linksYears = EventService.Tolerance.Years(1L),
        findingsLimit = EventService.Limit(10),
        leadsKm = EventService.Tolerance.Km(1.0),
        leadsYears = EventService.Tolerance.Years(1L)
      )
    twin match
      case Twin.Memory =>
        val state = SharedState(CatalogueState.empty)
        use(
          EventService.InMemory(state, GeometryCodec(), proximity, clock, ids, exchange = Some(site)),
          EventExchange.InMemory(state),
          [B] => (work: ReadTx ?=> Either[Problems, B]) => work(using new ReadTx {}),
          moment
        )
      case Twin.Postgres =>
        TestDatabase.scratch("m8_event_exchange", collation = TestDatabase.Collation.Linguistic) { settings =>
          TestDatabase.opened(settings, Instance.Holder("event-exchange")) { database =>
            val _ = database.migrate().fold(problems => fail(problems.toString), identity)
            val repository = PostgresEventRepository(
              Vector.empty,
              linksKm = EventService.Tolerance.Km(1.0),
              linksYears = EventService.Tolerance.Years(1L),
              EventService.Limit(10),
              leadsKm = EventService.Tolerance.Km(1.0),
              leadsYears = EventService.Tolerance.Years(1L),
              Some(site)
            )
            use(
              EventService(
                database.transactor,
                repository,
                Event.Query.SourceFilter.none,
                Vector.empty,
                GeometryCodec(),
                clock
              ),
              EventExchange(PostgresEventExchange()),
              [B] =>
                (work: ReadTx ?=> Either[Problems, B]) => database.transactor.readOnly(database.transactor.read(work)),
              moment
            )
          }
        }

  Twin.values.foreach { twin =>
    test(s"${twin.label}: canonical events retain identity, exact geometry and ordered related rows"):
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Unattributed(Creator.Surface.Rest)
      withWorld(twin) { (service, exchange, read, moment) =>
        val id = Event.Id("z_first")
        val input = Event.Put(
          Event.Label("A battle"),
          Event.Kind("battle"),
          Event.TimeSpan(notBefore = Some(Year(-1310L)), beginBy = None, endFrom = None, notAfter = Some(Year(-1290L))),
          Event.Historicity("attested"),
          Some(Event.Geometry("""{"type":"Point","coordinates":[34.61234567890123,40]}""")),
          None,
          None,
          None,
          None,
          Some(Event.Scale.Regional),
          Vector.empty,
          Vector.empty,
          Vector(
            Event.Participant(id, Event.Participant.Actor("𐐀"), Event.Participant.Role("ally"), None),
            Event.Participant(id, Event.Participant.Actor("\uE000"), Event.Participant.Role("ally"), None)
          )
        )
        assert(service.put(id, input).isRight)
        assert(service.put(Event.Id("a_second"), input.modify(_.participants).setTo(Vector.empty)).isRight)
        def records(
            scope: Bundle.Scope,
            after: Option[Id[Record]],
            size: Bundle.PageSize
        ): Vector[EventExchange.Recorded] =
          read(exchange.records(scope, after, size)).fold(problems => fail(problems.toString), identity)
        val whole = records(Bundle.Scope(None), None, Bundle.PageSize(10))
        assertEquals(whole.map(_.event.id), Vector(id, Event.Id("a_second")))
        val first = records(Bundle.Scope(None), None, Bundle.PageSize(1))
        assertEquals(first ++ records(Bundle.Scope(None), Some(first.head.mark.uid), Bundle.PageSize(1)), whole)
        assertEquals(
          whole.head.participants.map(_.actor),
          Vector(Event.Participant.Actor("\uE000"), Event.Participant.Actor("𐐀"))
        )
        val line = EventLine.of(whole.head, Map.empty).fold(problems => fail(problems.toString), identity)
        assertEquals(readFromString[EventLine](writeToString(line)), line)
        assertEquals(line.scale, Some(Event.Scale.Regional))
        val cutoff = whole.map(_.mark.updated).max
        assertEquals(records(Bundle.Scope(Some(cutoff)), None, Bundle.PageSize(10)), Vector.empty)
        val _ = moment.updateAndGet(_.plusSeconds(1L))
        assert(service.rename(from = id, Event.Id("renamed")).isRight)
        val since = records(Bundle.Scope(Some(cutoff)), None, Bundle.PageSize(10))
        assertEquals(since.map(_.event.id), Vector(Event.Id("renamed")))
        assertEquals(since.head.mark.uid, whole.head.mark.uid)
        assertEquals(since.head.mark.origin, whole.head.mark.origin)
        assertEquals(since.head.mark.creator, whole.head.mark.creator)
      }
  }
