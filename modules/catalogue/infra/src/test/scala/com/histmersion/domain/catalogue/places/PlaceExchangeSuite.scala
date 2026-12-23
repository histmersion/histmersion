package com.histmersion
package domain.catalogue.places

import domain.catalogue.events.GeometryCodec
import domain.catalogue.gazetteer.GazetteerService
import domain.catalogue.stored.exchange.{GeometryHex, PlaceLine}
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import util.data.exchange.{Bundle, Carried}
import util.database.{Instance, SharedState, TestDatabase}
import util.database.Sql.written
import util.identity.{Origin, Record}

import com.augustnagro.magnum.sql
import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneId, ZoneOffset}
import java.util.UUID
import java.util.concurrent.atomic.{AtomicLong, AtomicReference}

final class PlaceExchangeSuite extends FunSuite:
  private enum Twin(val label: String):
    case Memory extends Twin("memory")
    case Postgres extends Twin("postgres")

  private def withWorld[A](twin: Twin)(
      use: (
          PlaceService,
          PlaceExchange,
          [B] => (ReadTx ?=> Either[Problems, B]) => Either[Problems, B],
          [B] => (WriteTx ?=> Either[Problems, B]) => Either[Problems, B],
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
    twin match
      case Twin.Memory =>
        val state = SharedState(CatalogueState.empty)
        use(
          PlaceService.InMemory(
            state,
            GeometryCodec(),
            GazetteerService.ToleranceKm(10.0),
            exchange = Some(site),
            candidates = Place.Search.Candidates(200)
          ),
          PlaceExchange.InMemory(state),
          [B] => (work: ReadTx ?=> Either[Problems, B]) => work(using new ReadTx {}),
          [B] => (work: WriteTx ?=> Either[Problems, B]) => work(using new WriteTx {}),
          moment
        )
      case Twin.Postgres =>
        TestDatabase.scratch("m8_place_exchange", collation = TestDatabase.Collation.Linguistic) { settings =>
          TestDatabase.opened(settings, Instance.Holder("place-exchange")) { database =>
            val _ = database.migrate().fold(problems => fail(problems.toString), identity)
            use(
              PlaceService(
                database.transactor,
                PostgresPlaceRepository(GazetteerService.ToleranceKm(10.0), Some(site)),
                PlaceService.Site(Year(1800L), Place.Search.Candidates(200))
              ),
              PlaceExchange(PostgresPlaceExchange()),
              [B] => (work: ReadTx ?=> Either[Problems, B]) => database.transactor.snapshot(work),
              [B] => (work: WriteTx ?=> Either[Problems, B]) => database.transactor.write(work),
              moment
            )
          }
        }

  Twin.values.foreach { twin =>
    test(s"${twin.label}: owner writes preserve place identity, strict scopes and archive projections"):
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Unattributed(Creator.Surface.Rest)
      withWorld(twin) { (service, exchange, read, _, moment) =>
        val input = Place.Add(
          Place.Id("z_first"),
          Place.Label("A site"),
          Place.Kind("site"),
          Place.Point(lat = Place.Lat(40.0), lon = Place.Lon(34.6)),
          Place.Source("fixture"),
          Vector(Place.Name.Value("𐐀"), Place.Name.Value("\uE000")),
          None,
          Some(Place.Period(start = None, end = Some(Year(-1100L))))
        )
        assert(service.add(input).isRight)
        assert(service.add(input.modify(_.id).setTo(Place.Id("a_second"))).isRight)
        assertEquals(
          read(exchange.candidates).map(_.map(_.id)),
          Right(Vector(Place.Id("a_second"), input.id))
        )
        def records(
            scope: Bundle.Scope,
            after: Option[Id[Record]],
            size: Bundle.PageSize
        ): Vector[PlaceExchange.Recorded] =
          read(exchange.records(scope, after, size)).fold(problems => fail(problems.toString), identity)
        val whole = records(Bundle.Scope(None), None, Bundle.PageSize(10))
        assertEquals(whole.map(_.place.id), Vector(input.id, Place.Id("a_second")))
        assert(whole.forall(_.mark.creator == summon[Creator]))
        val first = records(Bundle.Scope(None), None, Bundle.PageSize(1))
        assertEquals(first ++ records(Bundle.Scope(None), Some(first.head.mark.uid), Bundle.PageSize(1)), whole)
        val line = PlaceLine.of(whole.head).fold(problems => fail(problems.toString), identity)
        assertEquals(
          line.names.map(_.name),
          Vector(Place.Name.Value("A site"), Place.Name.Value("\uE000"), Place.Name.Value("𐐀"))
        )
        val decoded = readFromString[PlaceLine](writeToString(line))
          .model(Bundle.File.Lines(1))
          .fold(problems => fail(problems.toString), identity)
        assertEquals(PlaceLine.of(decoded), Right(line))
        assertEquals(decoded.place.period, input.period.get)
        val cutoff = whole.map(_.mark.updated).max
        assertEquals(records(Bundle.Scope(Some(cutoff)), None, Bundle.PageSize(10)), Vector.empty)
        val _ = moment.updateAndGet(_.plusSeconds(1L))
        assert(service.rename(from = input.id, Place.Id("renamed")).isRight)
        val since = records(Bundle.Scope(Some(cutoff)), None, Bundle.PageSize(10))
        assertEquals(since.map(_.place.id), Vector(Place.Id("renamed")))
        assertEquals(since.head.mark.uid, whole.head.mark.uid)
        assertEquals(since.head.mark.origin, whole.head.mark.origin)
        assertEquals(since.head.mark.creator, whole.head.mark.creator)
      }

    test(s"${twin.label}: an import follows the other side's rename and removes a retired place"):
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Unattributed(Creator.Surface.Rest)
      withWorld(twin) { (service, exchange, read, write, _) =>
        val input = Place.Add(
          Place.Id("z_port"),
          Place.Label("A port"),
          Place.Kind("site"),
          Place.Point(lat = Place.Lat(40.0), lon = Place.Lon(34.6)),
          Place.Source("fixture"),
          Vector.empty,
          None,
          None
        )
        assert(service.add(input).isRight)
        val stored = read(exchange.records(Bundle.Scope(None), None, Bundle.PageSize(10)))
          .fold(problems => fail(problems.toString), identity)
        assertEquals(stored.map(_.place.id), Vector(input.id))
        val renamed = stored.map(_.modify(_.place.id).setTo(Place.Id("z_harbour")))
        assertEquals(write(exchange.imported(renamed, stored.map(_.mark.updated).max)), Right(()))
        assertEquals(read(exchange.candidates).map(_.map(_.id)), Right(Vector(Place.Id("z_harbour"))))
        assertEquals(
          read(exchange.labels(stored.map(_.mark.uid).toSet)),
          Right(stored.map(_.mark.uid -> Place.Id("z_harbour")).toMap)
        )
        assertEquals(
          write(stored.map(_.mark.uid).foldLeft[Either[Problems, Unit]](Right(())) { (done, uid) =>
            done.flatMap(_ => exchange.removed(uid))
          }),
          Right(())
        )
        assertEquals(read(exchange.candidates), Right(Vector.empty))
      }

    test(s"${twin.label}: planning reads only the places a bundle names by id or by kind and label"):
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Unattributed(Creator.Surface.Rest)
      withWorld(twin) { (service, exchange, read, _, _) =>
        val input = Place.Add(
          Place.Id("z_first"),
          Place.Label("A site"),
          Place.Kind("site"),
          Place.Point(lat = Place.Lat(40.0), lon = Place.Lon(34.6)),
          Place.Source("fixture"),
          Vector.empty,
          None,
          None
        )
        assert(service.add(input).isRight)
        assert(
          service.add(input.modify(_.id).setTo(Place.Id("a_second")).modify(_.label).setTo(Place.Label("Port"))).isRight
        )
        def named(ids: Set[Place.Id], labels: Set[(Place.Kind, Place.Label)]) =
          read(exchange.named(ids, labels)).map(_.map(_.id))
        assertEquals(named(Set(Place.Id("a_second")), Set.empty), Right(Vector(Place.Id("a_second"))))
        assertEquals(
          named(Set.empty, Set(Place.Kind("site") -> Place.Label("The A-site of"))),
          Right(Vector(input.id))
        )
        assertEquals(named(Set.empty, Set(Place.Kind("region") -> Place.Label("A site"))), Right(Vector.empty))
        assertEquals(read(exchange.seed), Right(PlaceExchange.Seed.of(Vector.empty)))
      }
  }

  test("the seed digest Postgres computes is the one the bundle reference hashes"):
    given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
    given Creator = Creator.Unattributed(Creator.Surface.Rest)
    TestDatabase.scratch("m8_place_seed", collation = TestDatabase.Collation.Linguistic) { settings =>
      TestDatabase.opened(settings, Instance.Holder("place-seed")) { database =>
        val _ = database.migrate().fold(problems => fail(problems.toString), identity)
        val service = PlaceService(
          database.transactor,
          PostgresPlaceRepository(GazetteerService.ToleranceKm(10.0), None),
          PlaceService.Site(Year(1800L), Place.Search.Candidates(200))
        )
        val ids = Vector(Place.Id("zz_b"), Place.Id("Zz_a"), Place.Id("zz_é"), Place.Id("zz_𐐀"))
        ids.foreach(id =>
          assert(
            service
              .add(
                Place.Add(
                  id,
                  Place.Label("Seed"),
                  Place.Kind("site"),
                  Place.Point(lat = Place.Lat(1.0), lon = Place.Lon(2.0)),
                  Place.Source("fixture"),
                  Vector.empty,
                  None,
                  None
                )
              )
              .isRight
          )
        )
        val seeded = database.transactor.write(Right(sql"UPDATE places SET dataset = 'seed'".update.written))
        assertEquals(seeded, Right(ids.size))
        assertEquals(
          database.transactor.read(PostgresPlaceExchange().seed),
          Right(PlaceExchange.Seed.of(ids))
        )
      }
    }

  test("EWKB geometry archives preserve each geometry family and reject malformed bytes"):
    val samples = Vector(
      """{"type":"Point","coordinates":[34.6,40]}""",
      """{"type":"LineString","coordinates":[[0,0],[1,1]]}""",
      """{"type":"Polygon","coordinates":[[[0,0],[1,0],[1,1],[0,0]]]}""",
      """{"type":"MultiPoint","coordinates":[[0,0],[1,1]]}""",
      """{"type":"MultiLineString","coordinates":[[[0,0],[1,1]]]}""",
      """{"type":"MultiPolygon","coordinates":[[[[0,0],[1,0],[1,1],[0,0]]]]}""",
      """{"type":"GeometryCollection","geometries":[{"type":"Point","coordinates":[0,0]}]}"""
    )
    samples.foreach { sample =>
      val encoded = GeometryHex.of(Place.Geometry.lifted(sample)).fold(problems => fail(problems.toString), identity)
      assertEquals(GeometryHex.geometry(encoded).flatMap(GeometryHex.of), Right(encoded))
    }
    assert(GeometryHex.geometry(GeometryHex("0101")).isLeft)
    assert(GeometryHex.of(Place.Geometry("broken")).isLeft)
