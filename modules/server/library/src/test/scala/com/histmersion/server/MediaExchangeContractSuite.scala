package com.histmersion
package server

import domain.kernel.database.WriteTx
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.rights.{Attribution, Licence}
import domain.library.LibraryState
import domain.library.sources.{PostgresSourceFacts, PostgresSourceRepository, Samples, Source, SourceService}
import domain.media.{MediaExchange, PostgresMediaExchange}
import domain.media.assets.{Asset, AssetRepo, AssetService, LicenceCheck, Name, PostgresLicenceCheck, Rights}
import domain.media.links.{AssetLink, AssetLinkRepo, AssetLinkService, LinkAliases}
import util.data.exchange.{Bundle, Kind}
import util.database.{Instance, SharedMemory, TestDatabase}
import util.identity.{Ids, Record, Tombstone}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.Random

import scala.annotation.tailrec

final class MediaExchangeContractSuite extends FunSuite:
  import MediaExchangeContractSuite.*

  private def loaded[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)

  private def stale: Bundle.Time = Bundle.Time.now(Clock.fixed(Instant.parse("2020-01-01T00:00:00Z"), ZoneOffset.UTC))

  private def refused: Either[Problems, Unit] = Left(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))

  Twin.values.foreach { twin =>
    test(s"${twin.toString}: a carried figure, link or removal whose snapshot is stale is refused and changes nothing"):
      withWorld(twin) { world =>
        given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
        given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
        given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
        val creator = AssetServiceContract.creator
        val source = AssetServiceContract.source
        val _ = loaded(world.sources.put(AssetServiceContract.key, AssetServiceContract.written, creator))
        val _ = loaded(
          world.assets.addFigures(source, Vector(AssetServiceContract.figure(Name("a.png"), 1)), creator)
        )
        val first = loaded(world.assets.detail(source, Name("a.png")))
        val _ = loaded(world.assets.patch(source, Name("a.png"), AssetServiceContract.patch(first), creator))
        val current = loaded(world.assets.detail(source, Name("a.png")))
        assertNotEquals(current.revision, first.revision)
        val link = loaded(world.links.create(AssetLinkServiceContract.input(AssetLink.Kind.Place), creator))
        val links = loaded(world.links.list(AssetLink.Query.all))
        def unchanged(): Unit =
          assertEquals(loaded(world.assets.detail(source, Name("a.png"))), current)
          assertEquals(loaded(world.links.list(AssetLink.Query.all)), links)
        assertEquals(world.written(world.exchange.store(first, Some(first.revision), creator)), refused)
        unchanged()
        assertEquals(world.written(world.exchange.store(first, None, creator)), refused)
        unchanged()
        assertEquals(world.written(world.exchange.link(link.prepared, None, creator)), refused)
        unchanged()
        assertEquals(world.written(world.exchange.link(link.prepared, Some(stale), creator)), refused)
        unchanged()
        val removal = Tombstone(
          Id.lift[Record].carried(current.uid),
          Kind.Asset.record,
          current.provenance.origin,
          Record.Time.lift.carried(stale)
        )
        assertEquals(world.written(world.exchange.remove(removal, stale, creator)), refused)
        unchanged()
        assertEquals(
          world.written(
            world.exchange.store(current, Some(current.revision), creator)
          ),
          Right(())
        )
      }
  }

  Twin.values.foreach { twin =>
    test(s"${twin.toString}: a carried figure's attribution is stored and read back, and a line without it keeps it"):
      withWorld(twin) { world =>
        given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
        given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
        given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
        val creator = AssetServiceContract.creator
        val source = AssetServiceContract.source
        val _ = loaded(world.sources.put(AssetServiceContract.key, AssetServiceContract.written, creator))
        val _ = loaded(world.assets.addFigures(source, Vector(AssetServiceContract.figure(Name("a.png"), 1)), creator))
        val current = loaded(world.assets.detail(source, Name("a.png")))
        def moment(text: String): Asset.Time = Asset.Time.of(Clock.fixed(Instant.parse(text), ZoneOffset.UTC))
        val retrieved = Asset.Retrieved.lift.carried(moment("2030-01-05T00:00:00Z"))
        val attributedAt = moment("2030-01-06T00:00:00Z")
        val attributed = current
          .modify(_.origin)
          .setTo(
            Asset.Origin.Source(
              source,
              page = Some(Asset.Url("https://example.org/page")),
              original = Some(Asset.Url("https://example.org/a.png"))
            )
          )
          .modify(_.rights.url)
          .setTo(Some(Licence.Url("https://creativecommons.org/licenses/by/4.0/")))
          .modify(_.rights.author)
          .setTo(Some(Attribution.Author("A. Author")))
          .modify(_.rights.credit)
          .setTo(Some(Attribution.Credit("A. Credit")))
          .modify(_.retrieved)
          .setTo(Some(retrieved))
          .modify(_.provenance.updated)
          .setTo(attributedAt)
          .modify(_.revision)
          .setTo(Asset.revision(attributedAt))
        assertEquals(world.written(world.exchange.store(attributed, Some(current.revision), creator)), Right(()))
        def attribution(): Vector[MediaExchange.Figure] =
          loaded(world.written(world.exchange.figures(Bundle.Scope(None), None, Bundle.PageSize(10))))
        val expected = Vector(
          (
            Some(Asset.Url("https://example.org/page")),
            Some(Asset.Url("https://example.org/a.png")),
            Some(Licence.Url("https://creativecommons.org/licenses/by/4.0/")),
            Some(Attribution.Author("A. Author")),
            Some(Attribution.Credit("A. Credit")),
            Some(retrieved)
          )
        )
        def shown(figures: Vector[MediaExchange.Figure]) =
          figures.map(value =>
            (value.page, value.original, value.licenceUrl, value.author, value.credit, value.retrieved)
          )
        assertEquals(shown(attribution()), expected)
        val laterAt = moment("2030-01-07T00:00:00Z")
        val bare = attributed
          .modify(_.origin)
          .setTo(Asset.Origin.Source(source))
          .modify(_.rights)
          .setTo(Rights(attributed.rights.statement, None, None, None))
          .modify(_.retrieved)
          .setTo(None)
          .modify(_.caption)
          .setTo(Some(Asset.Caption("a later caption")))
          .modify(_.provenance.updated)
          .setTo(laterAt)
          .modify(_.revision)
          .setTo(Asset.revision(laterAt))
        assertEquals(world.written(world.exchange.store(bare, Some(Asset.revision(attributedAt)), creator)), Right(()))
        assertEquals(shown(attribution()), expected)
        assertEquals(attribution().map(_.caption), Vector(Some(Asset.Caption("a later caption"))))
      }
  }

  Twin.values.foreach { twin =>
    test(s"${twin.toString}: a figure's blob streams in bounded chunks that rebuild it; a changed size is refused"):
      withWorld(twin) { world =>
        given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
        given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
        val creator = AssetServiceContract.creator
        val source = AssetServiceContract.source
        val _ = loaded(world.sources.put(AssetServiceContract.key, AssetServiceContract.written, creator))
        val _ = loaded(
          world.assets.addFigures(source, Vector(AssetServiceContract.figure(Name("a.png"), 7)), creator)
        )
        val current = loaded(world.assets.detail(source, Name("a.png")))
        val figure = MediaExchange.Figure.of(current).getOrElse(fail("a source figure is carried"))
        val blob = Bundle.Blob(figure.sha256, figure.bytes)
        @tailrec def streamed(offset: MediaExchange.Offset, found: Vector[Vector[Byte]]): Vector[Vector[Byte]] =
          loaded(world.written(world.exchange.bytes(blob, offset, Bundle.Chunk(1)))) match
            case Some(part) if part.nonEmpty => streamed(MediaExchange.Offset.advanced(offset, part), found :+ part)
            case _                           => found
        val parts = streamed(MediaExchange.Offset.start, Vector.empty)
        assert(parts.forall(_.size == 1), parts.toString)
        assertEquals(parts.flatten, Vector[Byte](7, 42))
        assertEquals(
          world.written(
            world.exchange
              .bytes(blob.modify(_.bytes).setTo(Bundle.Bytes(1L)), MediaExchange.Offset.start, Bundle.Chunk(1))
          ),
          Left(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
        )
      }

    test(s"${twin.toString}: the licence check lists exactly the source figures with no licence, by code point"):
      withWorld(twin) { world =>
        given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
        given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
        val creator = AssetServiceContract.creator
        val source = AssetServiceContract.source
        val _ = loaded(world.sources.put(AssetServiceContract.key, AssetServiceContract.written, creator))
        val _ = loaded(
          world.assets.addFigures(
            source,
            Vector(
              AssetServiceContract.figure(Name("b.png"), 1),
              AssetServiceContract.figure(Name("a.png"), 2),
              AssetServiceContract.figure(Name("c.png"), 3)
            ),
            creator
          )
        )
        assertEquals(
          loaded(world.checks.gaps).map(_.item),
          Vector(
            LicenceCheck.Item("zqfig2001_tell/a.png"),
            LicenceCheck.Item("zqfig2001_tell/b.png"),
            LicenceCheck.Item("zqfig2001_tell/c.png")
          )
        )
        val licensed = loaded(world.assets.detail(source, Name("b.png")))
        val _ = loaded(world.assets.patch(source, Name("b.png"), AssetServiceContract.patch(licensed), creator))
        val gaps = loaded(world.checks.gaps)
        assertEquals(
          gaps.map(_.item),
          Vector(LicenceCheck.Item("zqfig2001_tell/a.png"), LicenceCheck.Item("zqfig2001_tell/c.png"))
        )
        assert(gaps.forall(gap => gap.detail.toString.startsWith("no licence")), gaps.toString)
      }
  }

  private def withWorld[A](twin: Twin)(use: World => A): A =
    val ids = Ids(TestLibraryDefaults.clock, Random(73))
    val origin = TestLibraryDefaults.origin
    val site = AssetService.Site(TestLibraryDefaults.clock, ids, origin)
    val sourceSite = Samples.site.modify(_.ids).setTo(ids).modify(_.origin).setTo(origin)
    twin match
      case Twin.Memory =>
        val shared = SharedMemory()
        val state = shared.cell(LibraryState.empty)
        val memory = Source.Media()
        use(
          World(
            SourceService.InMemory(state, sourceSite),
            AssetService.InMemory(state, memory, site),
            AssetLinkService.InMemory(state, memory, LinkAliases.Known[LibraryState](Map.empty, Map.empty), site),
            MediaExchange.InMemory(state, memory),
            LicenceCheck.InMemory(state, memory),
            new Written:
              def apply[A](work: WriteTx ?=> Either[Problems, A]): Either[Problems, A] =
                shared.atomically(work(using new WriteTx {}))
          )
        )
      case Twin.Postgres =>
        TestDatabase.scratch("media_exchange_contract", collation = TestDatabase.Collation.Linguistic) { settings =>
          TestDatabase.opened(settings, Instance.Holder("media-exchange-contract")) { database =>
            val _ = loaded(database.migrate())
            val facts = PostgresSourceFacts(PostgresSourceRepository())
            use(
              World(
                SourceService(
                  database.transactor,
                  PostgresSourceRepository(),
                  sourceSite,
                  Source.Referrer.Registry.none
                ),
                AssetService(database.transactor, AssetRepo(), facts, site),
                AssetLinkService(
                  database.transactor,
                  AssetLinkRepo(),
                  facts,
                  LinkAliases.Known[Unit](Map.empty, Map.empty),
                  site
                ),
                MediaExchange(PostgresMediaExchange()),
                LicenceCheck(database.transactor, PostgresLicenceCheck()),
                new Written:
                  def apply[A](work: WriteTx ?=> Either[Problems, A]): Either[Problems, A] =
                    database.transactor.write(work)
              )
            )
          }
        }

object MediaExchangeContractSuite:
  enum Twin:
    case Memory, Postgres

  trait Written:
    def apply[A](work: WriteTx ?=> Either[Problems, A]): Either[Problems, A]

  final case class World(
      sources: SourceService,
      assets: AssetService,
      links: AssetLinkService,
      exchange: MediaExchange,
      checks: LicenceCheck,
      written: Written
  )
