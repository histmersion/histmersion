package com.histmersion
package server

import domain.kernel.database.{ReadTx, WriteTx}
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
import domain.media.assets.{Asset, AssetService, IdentityStore, SourceFacts}
import domain.media.links.AssetLinkRepo
import domain.media.links.AssetLinkService
import domain.media.links.{AssetLink, LinkAliases, PostgresMediaReferences}
import util.database.{Instance, TestDatabase}
import util.identity.RecordService
import util.identity.{Ids, OriginService, PostgresOriginRepository, PostgresRecordRepository}
import util.nonempty.NonEmptyVector

import java.time.{Clock, Duration}
import java.util.Random
import java.util.concurrent.atomic.AtomicBoolean

class PostgresAssetLinkServiceSuite extends AssetLinkServiceContract:
  protected def withWorld[A](use: AssetLinkServiceContract.World => A): A =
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
          Clock.offset(TestComposition.clock, Duration.ofHours(1)),
          Ids(TestComposition.clock, Random(71)),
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
                clock = TestComposition.clock,
                passages = TestComposition.passages,
                fullText = Body.Length(60000),
                chunk = Body.Length(4000),
                mentions = ArticleMentions.none,
                ids = Ids(TestComposition.clock, Random(67)),
                origin = here
              ),
              Source.Referrer.Registry(
                Vector(
                  MediaReferrer(PostgresMediaReferences(), TestComposition.clock),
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
          )
        )
      }
    }
