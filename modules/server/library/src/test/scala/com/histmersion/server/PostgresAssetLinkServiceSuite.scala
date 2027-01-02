package com.histmersion
package server

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.sources.{
  ArticleMentions,
  Body,
  LibraryLinkAliases,
  MediaReferrer,
  PostgresSourceFacts,
  PostgresSourceRepository,
  Source,
  SourceService
}
import domain.media.assets.AssetRepo
import domain.media.assets.IdentityService
import domain.media.assets.{Asset, AssetService, IdentityStore, Name, SourceFacts}
import domain.media.links.AssetLinkRepo
import domain.media.links.AssetLinkService
import domain.media.links.{AssetLink, LinkAliases, PostgresMediaReferences}
import util.database.{DatabaseSettings, Instance, TestDatabase}
import util.identity.RecordService
import util.identity.{Ids, OriginService, PostgresOriginRepository, PostgresRecordRepository}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

import java.time.{Clock, Duration}
import java.util.Random
import java.util.concurrent.atomic.AtomicBoolean

class PostgresAssetLinkServiceSuite extends AssetLinkServiceContract:
  protected def withWorld[A](use: AssetLinkServiceContract.World => A): A = stored((world, _) => use(world))

  private def tables(settings: DatabaseSettings): Map[String, Vector[String]] =
    TestDatabase.contents(settings, Set("spatial_ref_sys"))

  private def changed(before: Map[String, Vector[String]], after: Map[String, Vector[String]]): Set[String] =
    (before.keySet ++ after.keySet).filter(table => before.get(table) != after.get(table))

  test("link writes change only the links and their identities; refusals and repeated deletes change nothing"):
    stored { (world, settings) =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      def loaded[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)
      val creator = AssetLinkServiceContract.creator
      val _ = loaded(world.sources.put(AssetServiceContract.key, AssetServiceContract.written, creator))
      val _ = loaded(
        world.assets.addFigures(
          AssetLinkServiceContract.source,
          Vector(AssetServiceContract.figure(Name("a.png"), 1)),
          creator
        )
      )
      val input = AssetLinkServiceContract.input(AssetLink.Kind.Place)
      val initial = tables(settings)
      val made = loaded(world.links.create(input, creator))
      val created = tables(settings)
      assertEquals(
        changed(before = initial, after = created),
        Set("asset_links", "sequence:asset_links_id_seq", "log_writes", "sequence:log_writes_seq_seq")
      )
      assertEquals(loaded(world.links.create(input, creator)), made)
      assertEquals(tables(settings), created)
      assert(world.links.create(input.modify(_.name).setTo(Name("absent.png")), creator).isLeft)
      assertEquals(tables(settings), created)
      assertEquals(loaded(world.links.delete(made.number, creator)), AssetLink.Deleted.Removed)
      val deleted = tables(settings)
      assertEquals(
        changed(before = created, after = deleted),
        Set("asset_links", "tombstones", "log_writes", "sequence:log_writes_seq_seq")
      )
      assertEquals(loaded(world.links.delete(made.number, creator)), AssetLink.Deleted.Absent)
      assertEquals(tables(settings), deleted)
    }

  private def stored[A](use: (AssetLinkServiceContract.World, DatabaseSettings) => A): A =
    TestDatabase.scratch("media_links", collation = TestDatabase.Collation.Linguistic) { settings =>
      TestDatabase.opened(settings, Instance.Holder("asset-link-service-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val here = OriginService(database.transactor, PostgresOriginRepository())
          .here()
          .fold(problems => fail(problems.toString), _.id)
        val repository = PostgresSourceRepository()
        val library = PostgresSourceFacts(repository)
        val refusing = AtomicBoolean(false)
        val facts = new SourceFacts:
          def current(source: Asset.Source)(using ReadTx): Either[Problems, Asset.Source] = library.current(source)
          def locked(source: Asset.Source)(using WriteTx): Either[Problems, Asset.Source] = library.locked(source)
          def touch(source: Asset.Source, at: Asset.Time)(using WriteTx): Either[Problems, Unit] =
            library
              .touch(source, at)
              .flatMap(_ =>
                if refusing.get() then Left(NonEmptyVector.one(Asset.Problem.MissingSource(source))) else Right(())
              )
        val site = AssetService.Site(
          Clock.offset(TestLibraryDefaults.clock, Duration.ofHours(1)),
          Ids(TestLibraryDefaults.clock, Random(71)),
          here
        )
        val aliases = LibraryLinkAliases(
          repository,
          LinkAliases.Known[Unit](
            Map.empty,
            Map(
              AssetLink.Target(AssetLink.Kind.Place, AssetLinkServiceContract.oldPlace) -> AssetLink.Target(
                AssetLink.Kind.Place,
                AssetLinkServiceContract.place
              )
            )
          )
        )
        use(
          AssetLinkServiceContract.World(
            sources = SourceService(
              database.transactor,
              repository,
              SourceService.Site(
                clock = TestLibraryDefaults.clock,
                passages = TestLibraryDefaults.passages,
                fullText = Body.Length(60000),
                chunk = Body.Length(4000),
                mentions = ArticleMentions.none,
                ids = Ids(TestLibraryDefaults.clock, Random(67)),
                origin = here
              ),
              Source.Referrer.Registry(
                Vector(
                  MediaReferrer(PostgresMediaReferences(), TestLibraryDefaults.clock),
                  AssetLinkServiceContract.Refusing(refusing)
                )
              )
            ),
            assets =
              AssetService(transactor = database.transactor, sources = facts, site = site, repository = AssetRepo()),
            links = AssetLinkService(
              transactor = database.transactor,
              sources = facts,
              aliases = aliases,
              site = site,
              repository = AssetLinkRepo()
            ),
            identities = IdentityService(
              database.transactor,
              IdentityStore(),
              RecordService(database.transactor, PostgresRecordRepository())
            ),
            refusing = refusing
          ),
          settings
        )
      }
    }
