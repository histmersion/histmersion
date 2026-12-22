package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.ingest.ConversionService
import domain.library.notes.{NoteImportService, SourceNote}
import domain.library.notes.stored.NoteYaml
import domain.library.sources.{
  ArticleMentions,
  Body,
  PostgresCoverSources,
  PostgresFigureSources,
  PostgresSourceFacts,
  PostgresSourceRepository,
  Source,
  SourceService
}
import domain.media.assets.AssetRepo
import domain.media.assets.DisplayService
import domain.media.assets.DisplayedRepo
import domain.media.assets.MediaRepo
import domain.media.assets.PictureService
import domain.media.assets.ReadService
import domain.media.assets.{Asset, AssetService, SourceFacts, TargetFacts}
import domain.media.covers.{CoverCandidateStore, CoverService, OpenLibraryService, SourcePictures}
import domain.media.figures.{FigureStore, IllustrationService}
import domain.media.imports.ImportStore
import kernel.Like
import util.database.{Database, DatabaseSettings, Instance, TestDatabase}
import util.database.Sql.rows
import util.identity.{Ids, OriginService, PostgresOriginRepository}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

import java.time.{Clock, Duration}
import java.util.Random

open class PostgresAssetServiceSuite extends AssetServiceContract:
  protected def folding: Like.Folding = Like.Folding.Unicode
  protected def collation: TestDatabase.Collation = TestDatabase.Collation.Linguistic
  protected def scratch: String = "media_assets"

  test("a new source stores its creator without absent outer fields"):
    withDatabase { database =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val text = SourceNote.Text("---\ncitekey: zq_creator\ntitle: Creator\n---\nNotes.")
      val note = NoteYaml().read(text).getOrElse(fail("the fixture note did not parse"))
      val asked = note.imported(text, None, None, None).fold(problems => fail(problems.toString), identity)
      val _ = LibraryOracleServer
        .stored(database)
        .imported(asked, Creator.Manual(Creator.Part.Unrecorded))
        .fold(problems => fail(problems.toString), identity)
      val columns = database.transactor
        .read(sql"SELECT creator::text FROM sources WHERE citekey='zq_creator'".query[String].rows)
        .fold(problems => fail(problems.toString), identity)
      assertEquals(columns, Vector("""{"kind": "manual"}"""))
    }

  protected def withDatabase[A](use: Database => A): A = withScratch((_, database) => use(database))

  private def withScratch[A](use: (DatabaseSettings, Database) => A): A =
    TestDatabase.scratch(scratch, collation = collation) { settings =>
      TestDatabase.opened(settings, Instance.Holder("asset-service-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        use(settings, database)
      }
    }

  protected def withWorld[A](refusing: Boolean)(use: AssetServiceContract.World => A): A =
    withScratch { (settings, database) =>
      val here = OriginService(database.transactor, PostgresOriginRepository())
        .here()
        .fold(problems => fail(problems.toString), _.id)
      val repository = PostgresSourceRepository()
      val library = PostgresSourceFacts(repository)
      val site = AssetService.Site(
        clock = Clock.offset(TestComposition.clock, Duration.ofHours(1)),
        ids = Ids(TestComposition.clock, Random(71)),
        origin = here
      )
      val facts = new SourceFacts:
        def current(source: Asset.Source)(using ReadTx): Either[Problems, Asset.Source] = library.current(source)
        override def admitted(source: Asset.Source)(using ReadTx): Either[Problems, Asset.Source] =
          library.admitted(source)
        def locked(source: Asset.Source)(using WriteTx): Either[Problems, Asset.Source] = library.locked(source)
        def touch(source: Asset.Source, at: Asset.Time)(using WriteTx): Either[Problems, Unit] =
          library.touch(source, at).flatMap { _ =>
            if refusing then Left(NonEmptyVector.one(Asset.Problem.MissingSource(source))) else Right(())
          }
      val sources = SourceService(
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
        Source.Referrer.Registry.none
      )
      val assets =
        AssetService(transactor = database.transactor, sources = facts, site = site, repository = AssetRepo())
      val pictures = PictureService(
        transactor = database.transactor,
        sources = facts,
        targets = TargetFacts.Known[Unit](AssetServiceContract.locations),
        site = site,
        assets = AssetRepo()
      )
      val displays = DisplayService(
        transactor = database.transactor,
        sources = facts,
        targets = TargetFacts.Known[Unit](AssetServiceContract.locations),
        site = site,
        assets = AssetRepo(),
        pictures = DisplayedRepo()
      )
      val imports = ImportStore(database.transactor, site.clock)
      use(
        AssetServiceContract.World(
          sources = sources,
          conversion = ConversionService(database.transactor, sources, assets),
          notes = NoteImportService(database.transactor, sources, assets),
          assets = assets,
          pictures = pictures,
          displays = displays,
          reads = ReadService(transactor = database.transactor, sources = facts, repository = MediaRepo()),
          figures = FigureStore(database.transactor, PostgresFigureSources(), site.clock),
          illustrations =
            IllustrationService(database.transactor, assets, pictures, displays, SourceIllustrations(sources)),
          transactions = database.transactor,
          imports = imports,
          openLibrary = OpenLibraryService(database.transactor, assets, pictures, displays, imports),
          sourcePictures =
            SourcePictures(assets, OpenLibraryService(database.transactor, assets, pictures, displays, imports)),
          coverCandidates = CoverCandidateStore(database.transactor, PostgresCoverSources()),
          cover = CoverService(
            database.transactor,
            AssetService(database.transactor, AssetRepo(), facts, site),
            PictureService(
              database.transactor,
              AssetRepo(),
              facts,
              TargetFacts.Known[Unit](AssetServiceContract.locations),
              site
            ),
            DisplayService(
              database.transactor,
              AssetRepo(),
              DisplayedRepo(),
              facts,
              TargetFacts.Known[Unit](AssetServiceContract.locations),
              site
            )
          ),
          stored = (oracle, providers) => ImportRows.ofProviders(settings, oracle, providers)
        )
      )
    }
