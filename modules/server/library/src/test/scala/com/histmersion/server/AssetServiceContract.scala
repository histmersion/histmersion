package com.histmersion
package server

import api.library.{Citekey as WireCitekey, LibraryOperations}
import api.library.notes.Seed
import api.library.sources.{Import as WireImport, Imported as WireImported, Source as WireSource}
import config.plugins.PluginsConfig
import config.settings.Layers
import domain.catalogue.places.Place
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.paging.Paging
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.rights.{Attribution, Licence}
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.ingest.{ConversionService, Converter, Ingest, Originals, StoredOriginals, Upload, Worker}
import domain.library.notes.{NoteFiles, NoteImportService, SourceNote}
import domain.library.notes.stored.NoteYaml
import domain.library.sources.{Body, Import, Put, Source, SourceService}
import domain.library.stored.StoredIngest
import domain.media.assets.{
  Asset,
  AssetService,
  Bytes,
  DisplayedPicture,
  DisplayService,
  FigureHeader,
  MediaItem,
  MediaRole,
  Mime,
  Name,
  NewFigure,
  PictureService,
  PictureTarget,
  ProviderAsset,
  ReadService,
  Rights,
  TargetFacts
}
import domain.media.covers.{
  CoverCandidates,
  CoverChoice,
  CoverFiles,
  CoverRun,
  CoverService,
  OpenLibrary,
  OpenLibraryService,
  SourcePictures
}
import domain.media.figures.{FigurePick, FigureService, IllustrationService}
import domain.media.imports.{ImportCheck, ImportService, MediaHttp, MediaRequests}
import kernel.Like
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import plugin.api.{Plugin, Registry, SourceCollection, SourceFetcher}
import util.database.{DatabaseSettings, Savepoints, SharedState, SharedTransactor}
import util.http.{Client, Http, Response, Status}
import util.identity.Ids
import util.jobs.{Job, JobService}
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector
import util.plugins.{PluginHost, PluginSet, ProviderCalled, Staged}
import util.plugins.guard.{Guarded, PluginLog}
import util.process.{Argument, ExitCode, Processes, Ran, Tool}
import util.runtime.{Live, Scope}
import util.settings.Access
import util.storage.{Content, Files, Key, Location}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.optics.syntax.*
import munit.{Assertions, FunSuite}
import sttp.client4.{asByteArrayAlways, basicRequest, DefaultSyncBackend}
import sttp.model.Uri
import sttp.tapir.server.netty.NettyConfig
import sttp.tapir.server.netty.sync.NettySyncServer

import java.time.{Duration, Instant}
import java.util.Random
import java.util.concurrent.atomic.AtomicReference

import scala.caps.SharedCapability

abstract class AssetServiceContract extends FunSuite:
  import AssetServiceContract.*

  protected def withWorld[A](refusing: Boolean)(use: World => A): A
  protected def folding: Like.Folding

  private def admitted[A](refusing: Boolean = false)(work: World => Granted.MediaWrite ?=> A): A =
    withWorld(refusing) { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val _ = loaded(world.sources.put(key, written, creator))
      work(world)
    }

  private def loaded[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  private def figures(world: World): Vector[Asset] = loaded(world.assets.figures(source))

  test("an Open Library cover sequence reports, requests, stores, links and checkpoints what it found"):
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      OpenLibraryCovers.checked(world, illustrationRules)
      world.database.foreach(ImportRows.intact)
    }

  private def coverRequest(mode: OpenLibraryService.Mode) = CoverRun.Request(
    CoverCandidates.Query(Some(source), CoverCandidates.Refresh.Reuse, CoverCandidates.Limit(20)),
    mode,
    covers = CoverRun.Include.Yes,
    illustrations = CoverRun.Include.Yes,
    Some(CoverChoice.Isbn("9781234567890")),
    creator
  )

  private def coverRun(world: World, fetch: OpenLibrary.Fetch^) =
    val local = new SourcePictures.Local:
      def acquire(source: Asset.Source, mode: OpenLibraryService.Mode, creator: Creator, files: CoverService.Files^)(
          using Granted.MediaWrite
      ): Either[Problems, SourcePictures.Local.Result] =
        Right(SourcePictures.Local.Result.Missing(Vector.empty, None, OpenLibraryService.Check.none))
    CoverRun(
      world.coverCandidates,
      world.assets,
      world.displays,
      world.sourcePictures,
      world.illustrations,
      local,
      CoverFiles(Bytes.Limit(1024L), unavailable),
      fetch,
      illustrationRules,
      unavailable
    )

  private def coverControl = new CoverRun.Control:
    def stop: Option[CoverRun.Stop] = None
    def progress(report: CoverRun.Report): Either[Problems, Unit] = Right(())

  test("a covers preview includes the explicit ISBN and illustration without downloads or writes"):
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val _ = loaded(world.sources.put(key, written.modify(_.calibre).setTo(Some(Source.CalibreId("42"))), creator))
      val _ = loaded(world.assets.addFigures(source, Vector(fitting(Name("fit.png"), 1)), creator))
      val fetch = new OpenLibrary.Fetch:
        def picture(key: CoverChoice.Key): Either[Problems, OpenLibrary.Download] = fail("preview downloaded a cover")
      val result = loaded(coverRun(world, fetch).run(coverRequest(OpenLibraryService.Mode.Preview), coverControl))
      result match
        case CoverRun.Outcome.Finished(report) =>
          assertEquals(report.entries.size, 2)
          report.entries.head match
            case CoverRun.Entry.Cover(_, SourcePictures.Result.Preview(_)) => ()
            case CoverRun.Entry.Cover(
                  _,
                  SourcePictures.Result.Stored(_) | SourcePictures.Result.Skipped(_) |
                  SourcePictures.Result.LocalSkipped(_) | SourcePictures.Result.Failed(_)
                ) | CoverRun.Entry.Illustration(_, _) | CoverRun.Entry.Refused(_, _, _) =>
              fail("the explicit ISBN was not previewed")
        case CoverRun.Outcome.Paused(_) | CoverRun.Outcome.Cancelled(_) => fail("preview stopped")
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), None)
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Illustration)), None)
      assertEquals(loaded(world.imports.checks(Asset.Provider("open-library"))), Vector.empty)
    }

  test("covers pause after publication and resume the retained illustration without repeating the cover"):
    admitted() { world =>
      val _ = loaded(world.assets.addFigures(source, Vector(fitting(Name("fit.png"), 1)), creator))
      val asked = AtomicReference(Vector.empty[CoverChoice.Key])
      val fetch = new OpenLibrary.Fetch:
        def picture(key: CoverChoice.Key): Either[Problems, OpenLibrary.Download] =
          val _ = asked.updateAndGet(_ :+ key)
          Right(OpenLibrary.Download.Picture(provider(Asset.Provider("open-library"), OpenLibrary.Key.stored(key), 2)))
      val stopped = AtomicReference(Option.empty[CoverRun.Stop])
      val control = new CoverRun.Control:
        def stop: Option[CoverRun.Stop] = stopped.get()
        def progress(report: CoverRun.Report): Either[Problems, Unit] =
          stopped.set(Some(CoverRun.Stop.Pause))
          Right(())
      val run = coverRun(world, fetch)
      loaded(run.run(coverRequest(OpenLibraryService.Mode.Apply), control)) match
        case CoverRun.Outcome.Paused(cursor) =>
          assertEquals(cursor.remaining.size, 1)
          assertEquals(cursor.report.entries.size, 1)
          assert(loaded(world.displays.sourcePicture(source, MediaRole.Cover)).nonEmpty)
          assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Illustration)), None)
          loaded(run.resume(cursor, coverControl)) match
            case CoverRun.Outcome.Finished(report)                          => assertEquals(report.entries.size, 2)
            case CoverRun.Outcome.Paused(_) | CoverRun.Outcome.Cancelled(_) => fail("resume stopped")
        case CoverRun.Outcome.Finished(_) | CoverRun.Outcome.Cancelled(_) => fail("the cover batch did not pause")
      assertEquals(asked.get().size, 1)
      assert(loaded(world.displays.sourcePicture(source, MediaRole.Illustration)).nonEmpty)
      assertEquals(loaded(world.imports.checks(Asset.Provider("open-library"))).size, 1)
    }

  test("a failed cover retains its checkpoint and the batch still selects an illustration"):
    admitted() { world =>
      val _ = loaded(world.assets.addFigures(source, Vector(fitting(Name("fit.png"), 1)), creator))
      val fetch = new OpenLibrary.Fetch:
        def picture(key: CoverChoice.Key): Either[Problems, OpenLibrary.Download] =
          Left(NonEmptyVector.one(CoverService.Problem.NotImage))
      loaded(coverRun(world, fetch).run(coverRequest(OpenLibraryService.Mode.Apply), coverControl)) match
        case CoverRun.Outcome.Finished(report) =>
          assertEquals(report.entries.size, 2)
          report.entries.head match
            case CoverRun.Entry.Cover(_, SourcePictures.Result.Failed(_)) => ()
            case CoverRun.Entry.Cover(
                  _,
                  SourcePictures.Result.Preview(_) | SourcePictures.Result.Stored(_) |
                  SourcePictures.Result.Skipped(_) | SourcePictures.Result.LocalSkipped(_)
                ) | CoverRun.Entry.Illustration(_, _) | CoverRun.Entry.Refused(_, _, _) =>
              fail("the failed cover was not reported")
        case CoverRun.Outcome.Paused(_) | CoverRun.Outcome.Cancelled(_) => fail("the failed cover stopped the run")
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), None)
      assert(loaded(world.displays.sourcePicture(source, MediaRole.Illustration)).nonEmpty)
      assertEquals(
        loaded(world.imports.checks(Asset.Provider("open-library"))).map(_.found),
        Vector(ImportCheck.Count(0))
      )
    }

  test("cancelling a cover batch before its first item publishes no state"):
    admitted() { world =>
      val fetch = new OpenLibrary.Fetch:
        def picture(key: CoverChoice.Key): Either[Problems, OpenLibrary.Download] = fail("cancelled run downloaded")
      val control = new CoverRun.Control:
        def stop: Option[CoverRun.Stop] = Some(CoverRun.Stop.Cancel)
        def progress(report: CoverRun.Report): Either[Problems, Unit] = fail("cancelled run made progress")
      loaded(coverRun(world, fetch).run(coverRequest(OpenLibraryService.Mode.Apply), control)) match
        case CoverRun.Outcome.Cancelled(report)                        => assertEquals(report.entries.size, 0)
        case CoverRun.Outcome.Finished(_) | CoverRun.Outcome.Paused(_) => fail("the run ignored cancellation")
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), None)
      assertEquals(loaded(world.imports.checks(Asset.Provider("open-library"))), Vector.empty)
    }

  test("disabling Open Library retains Calibre candidates and performs no remote request or checkpoint"):
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val _ = loaded(world.sources.put(key, written.modify(_.calibre).setTo(Some(Source.CalibreId("42"))), creator))
      val fetch = new OpenLibrary.Fetch:
        def picture(key: CoverChoice.Key): Either[Problems, OpenLibrary.Download] =
          fail("disabled Open Library was called")
      val request =
        coverRequest(OpenLibraryService.Mode.Apply).modify(_.providers.openLibrary).setTo(CoverRun.Include.No)
      loaded(coverRun(world, fetch).run(request, coverControl)) match
        case CoverRun.Outcome.Finished(report) =>
          assertEquals(report.entries.size, 1)
          report.entries.head match
            case CoverRun.Entry.Cover(_, SourcePictures.Result.Skipped(reason)) =>
              assertEquals(reason, OpenLibrary.Reason.NoKey)
            case CoverRun.Entry.Cover(
                  _,
                  SourcePictures.Result.Preview(_) | SourcePictures.Result.Stored(_) |
                  SourcePictures.Result.LocalSkipped(_) | SourcePictures.Result.Failed(_)
                ) | CoverRun.Entry.Illustration(_, _) | CoverRun.Entry.Refused(_, _, _) =>
              fail("the missing local cover was not reported")
        case CoverRun.Outcome.Paused(_) | CoverRun.Outcome.Cancelled(_) => fail("the local-only run stopped")
      assertEquals(loaded(world.imports.checks(Asset.Provider("open-library"))), Vector.empty)
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), None)
    }

  test("a Calibre-only cover batch walks its candidate sources in code-point order"):
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      Vector(
        key -> Source.CalibreId("42"),
        Citekey("zqb2002_beta") -> Source.CalibreId("43"),
        Citekey("zqa2003_alpha") -> Source.CalibreId("44")
      ).foreach { (citekey, calibre) =>
        val _ = loaded(world.sources.put(citekey, written.modify(_.calibre).setTo(Some(calibre)), creator))
      }
      val fetch = new OpenLibrary.Fetch:
        def picture(key: CoverChoice.Key): Either[Problems, OpenLibrary.Download] =
          fail("disabled Open Library was called")
      val request = coverRequest(OpenLibraryService.Mode.Apply)
        .modify(_.query)
        .setTo(CoverCandidates.Query(None, CoverCandidates.Refresh.Reuse, CoverCandidates.Limit(20)))
        .modify(_.illustrations)
        .setTo(CoverRun.Include.No)
        .modify(_.providers.openLibrary)
        .setTo(CoverRun.Include.No)
      loaded(coverRun(world, fetch).run(request, coverControl)) match
        case CoverRun.Outcome.Finished(report) =>
          assertEquals(
            report.entries.collect { case CoverRun.Entry.Cover(walked, _) => walked },
            Vector(Asset.Source("zqa2003_alpha"), Asset.Source("zqb2002_beta"), source)
          )
        case CoverRun.Outcome.Paused(_) | CoverRun.Outcome.Cancelled(_) => fail("the local-only run stopped")
    }

  test("locking source admission preserves the source and refuses a missing source"):
    admitted() { world =>
      val before = loaded(world.sources.get(key))
      assertEquals(world.assets.locked(source), Right(source))
      assertEquals(world.sources.get(key), Right(before))
      assert(world.assets.locked(Asset.Source("missing")).isLeft)
      assertEquals(figures(world), Vector.empty)
    }

  test("the ingest worker and re-OCR publish converted figures through the same owning services"):
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val first = figure(Name("first.png"), 1)
      val next = AtomicReference(
        Converter.Document(
          Body.Text("Converted ![](first.png)"),
          Converter.Pages(1),
          Converter.Images(1),
          Vector(first)
        )
      )
      val converter = new Converter:
        def convert(original: Originals.Download, quality: Converter.Quality): Either[Problems, Converter.Document] =
          Right(next.get())
      val originals =
        StoredOriginals(originals = Files.inMemory(Location.IngestOriginals), acquired = Files.inMemory(Location.Spool))
      val jobs = JobService.InMemory(
        SharedState(Map.empty[Id[Job], Job]),
        TestLibraryDefaults.clock,
        Ids(TestLibraryDefaults.clock, Random(193))
      )
      val queue =
        Ingest.Queue(world.sources, originals, jobs, TestLibraryDefaults.noItems, Upload.Size(1024L), StoredIngest)
      val worker = Worker(queue, world.sources, originals, jobs, converter, publication = Some(world.conversion))
      val job = loaded(
        worker.enqueue(
          Ingest(key, Ingest.Force.Safe, None),
          Upload(Upload.Name("fixture.pdf"), Upload.Bytes.lift.carried(first.bytes)),
          creator
        )
      )
      assert(Stage.same(one = loaded(worker.process(job.id)).stage, other = Stage.Done))
      val before = figures(world).head
      val sha = loaded(world.sources.get(key)).sha256
      assertEquals(loaded(world.sources.scan(key)), Some(next.get().body))
      assertEquals(before.figure, first)
      val second = first.modify(_.name).setTo(Name("renamed.png"))
      next.set(
        Converter.Document(
          Body.Text("Re-OCR ![](renamed.png)"),
          Converter.Pages(2),
          Converter.Images(1),
          Vector(second)
        )
      )
      val again = loaded(worker.reocr(key, Converter.Quality.High, creator))
      assert(Stage.same(one = loaded(worker.process(again.id)).stage, other = Stage.Done))
      assertEquals(figures(world).map(_.figure), Vector(second))
      assertEquals(figures(world).head.uid, before.uid)
      assertEquals(loaded(world.sources.get(key)).sha256, sha)
      assertEquals(loaded(world.sources.scan(key)), Some(next.get().body))
      val unconfigured = Worker(queue, world.sources, originals, jobs, converter)
      val rejected = loaded(unconfigured.reocr(key, Converter.Quality.Fast, creator))
      val afterFailure = new Ingest.Pictures:
        def stored(citekey: Citekey, creator: Creator)(using
            Granted.LibraryWrite
        ): Either[Problems, Option[Ingest.Note]] =
          Assertions.fail("picture selection ran after a refused conversion")
      val failed = loaded(unconfigured.process(rejected.id, afterFailure))
      assert(Stage.same(one = failed.stage, other = Stage.Failed))
      assert(failed.problems.exists(_.toVector.exists(_.`case` == Job.Entry.Case("Unconfigured"))))
      assertEquals(figures(world).map(_.figure), Vector(second))
      assertEquals(loaded(world.sources.scan(key)), Some(next.get().body))
    }

  test("post-ingest selects an illustration before its cover and re-OCR reselects without fetching the cover again"):
    verifyPostIngestPictures()

  final def verifyPostIngestPictures(): Unit =
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val next = AtomicReference(
        Converter.Document(
          Body.Text("Converted ![](assets/first.png)"),
          Converter.Pages(1),
          Converter.Images(1),
          Vector(fitting(Name("first.png"), 1))
        )
      )
      val converter = new Converter:
        def convert(original: Originals.Download, quality: Converter.Quality): Either[Problems, Converter.Document] =
          Right(next.get())
      val candidates = new CoverCandidates:
        def calibre(query: CoverCandidates.Query): Either[Problems, Vector[CoverCandidates.Keys]] =
          Assertions.fail("post-ingest read Calibre")
        def illustrations(query: CoverCandidates.Query): Either[Problems, Vector[Asset.Source]] =
          Assertions.fail("post-ingest skipped direct illustration selection")
        def covers(query: CoverCandidates.Query): Either[Problems, Vector[CoverCandidates.Keys]] =
          world.displays.sourcePicture(source, MediaRole.Cover).map { current =>
            if current.isEmpty then
              Vector(CoverCandidates.Keys(source, Some(CoverChoice.Isbn("9781234567890")), None, None))
            else Vector.empty
          }
      val remote = new OpenLibrary.Fetch:
        def picture(key: CoverChoice.Key): Either[Problems, OpenLibrary.Download] =
          Assertions.assert(world.displays.sourcePicture(source, MediaRole.Illustration).toOption.flatten.nonEmpty)
          Right(OpenLibrary.Download.Picture(remotePicture))
      val policy = new Authorizer.Policy:
        def permits(principal: Principal): Set[Grant.Name] = Set(Grant.MediaWrite.name)
      val pictures = IngestPictures(
        world.illustrations,
        candidates,
        world.openLibrary,
        Live.fixed(illustrationRules),
        unavailable,
        remote,
        Authorizer(policy)
      )
      val originals =
        StoredOriginals(originals = Files.inMemory(Location.IngestOriginals), acquired = Files.inMemory(Location.Spool))
      val jobs = JobService.InMemory(
        SharedState(Map.empty[Id[Job], Job]),
        TestLibraryDefaults.clock,
        Ids(TestLibraryDefaults.clock, Random(197))
      )
      val queue =
        Ingest.Queue(world.sources, originals, jobs, TestLibraryDefaults.noItems, Upload.Size(1024L), StoredIngest)
      val worker = Worker(queue, world.sources, originals, jobs, converter, publication = Some(world.conversion))
      val job = loaded(
        worker.enqueue(
          Ingest(key, Ingest.Force.Safe, None),
          Upload(Upload.Name("fixture.pdf"), Upload.Bytes.lift.carried(next.get().figures.head.bytes)),
          creator
        )
      )
      val done = loaded(worker.process(job.id, pictures))
      assert(Stage.same(one = done.stage, other = Stage.Done))
      assertEquals(done.progress.map(_.shown), Some("1 page(s) · illustration first.png · cover isbn:9781234567890"))
      val cover = loaded(world.displays.sourcePicture(source, MediaRole.Cover))
      next.set(
        Converter.Document(
          Body.Text("Converted ![](assets/first.png) ![](assets/second.png)"),
          Converter.Pages(2),
          Converter.Images(2),
          Vector(
            next.get().figures.head,
            fitting(Name("second.png"), 2)
              .modify(_.width)
              .setTo(Some(NewFigure.Width(1000)))
              .modify(_.height)
              .setTo(Some(NewFigure.Height(900)))
          )
        )
      )
      val again = loaded(worker.reocr(key, Converter.Quality.High, creator))
      val redone = loaded(worker.process(again.id, pictures))
      assert(Stage.same(one = redone.stage, other = Stage.Done))
      assertEquals(redone.progress.map(_.shown), Some("2 page(s) · illustration second.png"))
      val illustration =
        loaded(world.displays.sourcePicture(source, MediaRole.Illustration)).getOrElse(fail("no illustration"))
      assertEquals(loaded(world.assets.show(illustration.uid)).figure.name, Name("second.png"))
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), cover)
    }

  test("post-ingest media refusal keeps the completed conversion and records its optional failure"):
    verifyPostIngestRefusal()

  final def verifyPostIngestRefusal(): Unit =
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val image = fitting(Name("first.png"), 1)
      val document = Converter.Document(
        Body.Text("Converted ![](assets/first.png)"),
        Converter.Pages(1),
        Converter.Images(1),
        Vector(image)
      )
      val converter = new Converter:
        def convert(original: Originals.Download, quality: Converter.Quality): Either[Problems, Converter.Document] =
          Right(document)
      val policy = new Authorizer.Policy:
        def permits(principal: Principal): Set[Grant.Name] = Set.empty
      val pictures = IngestPictures(
        world.illustrations,
        world.coverCandidates,
        world.openLibrary,
        Live.fixed(illustrationRules),
        unavailable,
        RemoteCover(Right(OpenLibrary.Download.Picture(remotePicture))),
        Authorizer(policy)
      )
      val originals =
        StoredOriginals(originals = Files.inMemory(Location.IngestOriginals), acquired = Files.inMemory(Location.Spool))
      val jobs = JobService.InMemory(
        SharedState(Map.empty[Id[Job], Job]),
        TestLibraryDefaults.clock,
        Ids(TestLibraryDefaults.clock, Random(199))
      )
      val queue =
        Ingest.Queue(world.sources, originals, jobs, TestLibraryDefaults.noItems, Upload.Size(1024L), StoredIngest)
      val worker = Worker(queue, world.sources, originals, jobs, converter, publication = Some(world.conversion))
      val job = loaded(
        worker.enqueue(
          Ingest(key, Ingest.Force.Safe, None),
          Upload(Upload.Name("fixture.pdf"), Upload.Bytes.lift.carried(image.bytes)),
          creator
        )
      )
      val done = loaded(worker.process(job.id, pictures))
      assert(Stage.same(one = done.stage, other = Stage.Done))
      assert(done.progress.exists(_.shown.startsWith("1 page(s) · pictures unavailable:")))
      assertEquals(loaded(world.sources.scan(key)), Some(document.body))
      assertEquals(figures(world).map(_.figure), Vector(image))
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Illustration)), None)
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), None)
    }

  test("conversion publishes its body and replacement figures together and retains renamed figure metadata"):
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val original = figure(Name("before.png"), 1)
      val _ = loaded(world.assets.addFigures(source, Vector(original, figure(Name("gone.png"), 2)), creator))
      val before = loaded(world.assets.detail(source, original.name))
      val patched = loaded(world.assets.patch(source, original.name, patch(before), creator))
      val _ = loaded(world.displays.setSourcePicture(source, before.uid, MediaRole.Illustration, None, creator))
      val renamed = original.modify(_.name).setTo(Name("renamed.png"))
      val document = Converter.Document(
        Body.Text("Converted ![](renamed.png)"),
        Converter.Pages(1),
        Converter.Images(1),
        Vector(renamed)
      )
      val _ = loaded(world.conversion.publish(key, document, Source.Sha256("converted-sha"), creator))
      assertEquals(loaded(world.sources.scan(key)), Some(document.body))
      assertEquals(loaded(world.sources.get(key)).sha256, Some(Source.Sha256("converted-sha")))
      val after = figures(world).head
      assertEquals(after.uid, before.uid)
      assertEquals(after.figure, renamed)
      assertEquals(after.caption, patched.caption)
      assertEquals(after.rights, patched.rights)
      assertEquals(figures(world).size, 1)
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Illustration)).map(_.uid), Some(before.uid))
      val empty = Converter.Document(Body.Text("No figures remain"), Converter.Pages(1), Converter.Images(0))
      val _ = loaded(world.conversion.publish(key, empty, Source.Sha256("converted-again"), creator))
      assertEquals(loaded(world.sources.scan(key)), Some(empty.body))
      assertEquals(figures(world), Vector.empty)
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Illustration)), None)
    }

  test("a refused conversion figure write rolls back its converted body and source digest"):
    admitted(refusing = true) { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val before = loaded(world.sources.get(key))
      val scan = loaded(world.sources.scan(key))
      val document = Converter.Document(
        Body.Text("Must roll back"),
        Converter.Pages(1),
        Converter.Images(1),
        Vector(figure(Name("refused.png"), 1))
      )
      assert(world.conversion.publish(key, document, Source.Sha256("refused-sha"), creator).isLeft)
      assertEquals(loaded(world.sources.get(key)), before)
      assertEquals(loaded(world.sources.scan(key)), scan)
      assertEquals(figures(world), Vector.empty)
    }

  test("conversion publication joins an enclosing transaction and rolls back both owners on refusal"):
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val before = loaded(world.sources.get(key))
      val document = Converter.Document(
        Body.Text("Tentative body"),
        Converter.Pages(1),
        Converter.Images(1),
        Vector(figure(Name("tentative.png"), 1))
      )
      val refused = NonEmptyVector.one(Asset.Problem.MissingSource(Asset.Source("missing")))
      val result = world.transactions.atomically {
        for
          _ <- world.conversion.publish(key, document, Source.Sha256("tentative-sha"), creator)
          stored <- world.assets.figures(source)
          _ = assertEquals(stored.map(_.figure), document.figures)
          failure <- Left(refused)
        yield failure
      }
      assertEquals(result, Left(refused))
      assertEquals(loaded(world.sources.get(key)), before)
      assertEquals(loaded(world.sources.scan(key)), None)
      assertEquals(figures(world), Vector.empty)
    }

  test("HTTP note import publishes body and figures together and serves their original bytes"):
    admitted() { world =>
      val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
      val boot = TestLibraryComposition.Boot(TestLibraryDefaults.bundled, Vector(loopback), TestLibraryDefaults.owner)
      val base = boot.composition
      val composition = boot.serving(
        sources = world.sources,
        findings = base.findings,
        citations = base.citations,
        storedAssets = Some(world.assets),
        storedMediaTransactions = Some(world.transactions),
        storedMedia = Some(world.reads)
      )
      val asked = WireImport(
        text = WireImport.Text("---\ncitekey: zqfig2001_tell\ntitle: Local note\n---\nSource notes."),
        citekey = None,
        body = Some(WireSource.Scan("# Local note\n![Map](figures/a%20b.png)\n")),
        mtime = None,
        force = None,
        figures = Some(Vector(WireImport.Figure(WireImport.Figure.Name("a b.png"), WireImport.Figure.Base64("AQID")))),
        createdBy = None,
        via = None
      )
      assert(composition.libraryHandlers.answer(LibraryOperations.ImportSource, asked, Principal.Anonymous).isLeft)
      assertEquals(loaded(world.sources.get(key)).title, written.title)
      Scope.supervisedWith(composition) {
        def read[A](result: Either[Problems, A]): A =
          result.fold(problems => Assertions.fail(problems.toString), identity)
        val binding = summon[Scope].lendingWith(composition)(
          NettySyncServer(composition.options, NettyConfig.default.eventLoopConfig(NettyConfig.EventLoopConfig.nio))
            .host("127.0.0.1")
            .port(0)
            .addEndpoints(composition.served.toList)
            .start()
        )
        val client = DefaultSyncBackend()
        try
          val uri = Uri.unsafeParse(s"http://127.0.0.1:${binding.port}/api/sources/import")
          val response = basicRequest.post(uri).contentType("application/json").body(writeToString(asked)).send(client)
          Assertions.assertEquals(response.code.code, 200, response.body.toString)
          val report = readFromString[WireImported](response.body.getOrElse(Assertions.fail("no report")))
          Assertions.assertEquals(report.imported, WireImported.Count(1))
          Assertions.assertEquals(
            read(world.assets.figures(source)).map(_.provenance.creator),
            Vector(Creator.Unattributed(Creator.Surface.Rest))
          )
          Assertions.assertEquals(read(world.sources.scan(key)), Some(Body.Text("![Map](assets/a-b.png)")))
          val body = basicRequest
            .get(Uri.unsafeParse(s"http://127.0.0.1:${binding.port}/api/sources/zqfig2001_tell/view?section=body"))
            .send(client)
          Assertions.assertEquals(body.code.code, 200)
          Assertions.assertEquals(
            body.body,
            Right("![Map](http://localhost:8000/source/zqfig2001_tell/assets/a-b.png)")
          )
          val file = basicRequest
            .get(Uri.unsafeParse(s"http://127.0.0.1:${binding.port}/source/zqfig2001_tell/assets/a-b.png"))
            .response(asByteArrayAlways)
            .send(client)
          Assertions.assertEquals(file.code.code, 200)
          Assertions.assertEquals(file.body.toVector, Vector[Byte](1, 2, 3))
          val before = read(world.sources.get(key))
          val retained = read(world.assets.figures(source))
          val invalid = asked
            .modify(_.figures)
            .setTo(
              Some(
                Vector(
                  WireImport.Figure(
                    WireImport.Figure.Name("bad.png"),
                    WireImport.Figure.Base64("bad base64!")
                  )
                )
              )
            )
          val refused = basicRequest.post(uri).contentType("application/json").body(writeToString(invalid)).send(client)
          Assertions.assertEquals(refused.code.code, 400)
          Assertions.assertEquals(read(world.sources.get(key)), before)
          Assertions.assertEquals(read(world.assets.figures(source)), retained)
        finally
          client.close()
          binding.stop()
      }
    }

  test("HTTP seed imports only inside the corpus folder, skips older notes unless forced and serves the figures"):
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
      val note = Key("sources/zqfig2001_tell.md")
      val older = Key("older/zqfig2001_tell.md")
      val text = "---\ncitekey: zqfig2001_tell\ntitle: Seeded note\nmd_path: md/converted/paper.md\n---\nNotes."
      val outcome = Files.temporary(Location.Scratch) {
        val corpus = summon[Files]
        val _ = loaded(corpus.write(note, Content.utf8(text)))
        val _ = loaded(corpus.write(older, Content.utf8(text)))
        val _ =
          loaded(corpus.write(Key("md/converted/paper.md"), Content.utf8("# Seeded note\n![Map](figures/a%20b.png)\n")))
        val _ = loaded(corpus.write(Key("md/converted/figures/a b.png"), Content.ofVector(Vector[Byte](1, 2, 3))))
        val _ = loaded(corpus.write(Key("sources/notes.txt"), Content.utf8("not a note")))
        val _ = loaded(corpus.touch(note, Instant.parse("2100-01-01T00:00:00Z")))
        val _ = loaded(corpus.touch(older, Instant.parse("1970-01-02T00:00:00Z")))
        val olderDirectory = corpus.path(Key("older")).shown
        val boot = TestLibraryComposition.Boot(TestLibraryDefaults.bundled, Vector(loopback), TestLibraryDefaults.owner)
        val base = boot.composition
        val composition = boot.serving(
          sources = world.sources,
          findings = base.findings,
          citations = base.citations,
          storedAssets = Some(world.assets),
          storedMediaTransactions = Some(world.transactions),
          storedMedia = Some(world.reads),
          corpus = Some(corpus.path(Key.Root))
        )
        Scope.supervisedWith(composition) {
          val binding = summon[Scope].lendingWith(composition)(
            NettySyncServer(composition.options, NettyConfig.default.eventLoopConfig(NettyConfig.EventLoopConfig.nio))
              .host("127.0.0.1")
              .port(0)
              .addEndpoints(composition.served.toList)
              .start()
          )
          val client = DefaultSyncBackend()
          def seeded(body: String): (Int, String) =
            val response = basicRequest
              .post(Uri.unsafeParse(s"http://127.0.0.1:${binding.port}/api/seed"))
              .contentType("application/json")
              .body(body)
              .send(client)
            (response.code.code, response.body.fold(identity, identity))
          def report(body: String): WireImported =
            val (code, text) = seeded(body)
            Assertions.assertEquals(code, 200, text)
            readFromString[WireImported](text)
          def read[A](result: Either[Problems, A]): A =
            result.fold(problems => Assertions.fail(problems.toString), identity)
          try
            val first = report("""{"dir":"sources"}""")
            Assertions.assertEquals(first.imported, WireImported.Count(1))
            Assertions.assertEquals(first.failed, Vector.empty)
            Assertions.assertEquals(read(world.sources.get(key)).title, Source.Title("Seeded note"))
            Assertions.assertEquals(read(world.sources.scan(key)), Some(Body.Text("![Map](assets/a-b.png)")))
            val file = basicRequest
              .get(Uri.unsafeParse(s"http://127.0.0.1:${binding.port}/source/zqfig2001_tell/assets/a-b.png"))
              .response(asByteArrayAlways)
              .send(client)
            Assertions.assertEquals(file.code.code, 200)
            Assertions.assertEquals(file.body.toVector, Vector[Byte](1, 2, 3))
            val stale = report(s"""{"dir":"$olderDirectory"}""")
            Assertions.assertEquals(
              (stale.imported, stale.skipped),
              (WireImported.Count(0), Vector(WireCitekey("zqfig2001_tell")))
            )
            val forced = report("""{"dir":"older","force":true}""")
            Assertions.assertEquals((forced.imported, forced.skipped), (WireImported.Count(1), Vector.empty))
            val whole = report("{}")
            Assertions.assertEquals(whole.imported, WireImported.Count(0))
            Assertions.assertEquals(seeded("""{"dir":"../outside"}""")._1, 400)
            Assertions.assertEquals(seeded("""{"dir":"/"}""")._1, 400)
            Assertions.assertEquals(seeded("""{"dir":"missing"}""")._1, 404)
            Assertions.assertEquals(seeded("""{"dir":"sources/notes.txt"}""")._1, 409)
            Assertions.assertEquals(seeded("""{"dir":"sources","extra":1}""")._1, 400)
          finally
            client.close()
            binding.stop()
        }
      }
      assert(outcome.isRight, outcome.toString)
      val unconfigured = SeedControllers(
        None,
        NoteYaml(),
        FigureHeader,
        Bytes.Limit(1024L),
        world.notes,
        world.sources,
        LibraryAnswers()
      )
      assertEquals(
        unconfigured.seed(Seed(None, None)).left.map(_.toVector),
        Left(Vector(SeedControllers.Problem.Unconfigured))
      )
    }

  private def importedNote(
      figures: Vector[NewFigure],
      edited: Option[Import.Edited] = None
  ): NoteImportService.Prepared =
    val text = SourceNote.Text("---\ncitekey: zqfig2001_tell\ntitle: Imported note\n---\nSource notes.")
    val format = NoteYaml()
    val read = format.read(text).getOrElse(fail("the fixture note did not parse"))
    NoteImportService.Prepared(
      loaded(read.imported(text, None, Some(Body.Text("# Imported note\n![Map](figures/a%20b.png)\n")), edited)),
      figures
    )

  test("the seed assembly reports malformed notes and continues in code-point filename order"):
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val corpus = Files.inMemory(Location.Scratch)
      val directory = Key("wiki/sources")
      val first = directory / Key("a.md")
      val second = directory / Key("\uE000.md")
      val third = directory / Key("𐀀.md")
      val _ = loaded(corpus.write(first, Content.utf8("unframed")))
      val _ = loaded(corpus.write(third, Content.utf8("---\ncitekey: zq_seed_third\ntitle: Third\n---\nNotes.")))
      val _ = loaded(corpus.write(second, Content.utf8("---\ncitekey: zq_seed_second\ntitle: Second\n---\nNotes.")))
      val _ = loaded(corpus.write(directory / Key("ignore.txt"), Content.utf8("unframed")))
      val measure = new NewFigure.Measure:
        def file(name: Name, bytes: Bytes): NewFigure.File = NewFigure.File(name, bytes, None, None)
      val seed =
        NoteSeed(corpus, NoteFiles(corpus, NoteYaml(), measure, Bytes.Limit(1024L)), world.notes, world.sources)
      val report = loaded(seed.run(directory, NoteFiles.Overwrite.Replace, creator))
      assertEquals(report.notes.map(_.note), Vector(first, second, third))
      assertEquals(report.notes.head.outcome.left.map(_.toVector), Left(Vector(SourceNote.Problem.Unframed)))
      assert(report.notes.tail.forall(_.outcome.isRight))
      assertEquals(loaded(world.sources.get(Citekey("zq_seed_second"))).title, Source.Title("Second"))
      assertEquals(loaded(world.sources.get(Citekey("zq_seed_third"))).title, Source.Title("Third"))
    }

  test("the seed assembly rolls back a refused figure and still publishes the next note"):
    admitted(refusing = true) { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val before = loaded(world.sources.get(key))
      val corpus = Files.inMemory(Location.Scratch)
      val directory = Key("wiki/sources")
      val _ = loaded(
        corpus.write(directory / Key("a.md"), Content.utf8("---\ncitekey: zqfig2001_tell\ntitle: Refused\n---\nNotes."))
      )
      val _ = loaded(
        corpus.write(directory / Key("b.md"), Content.utf8("---\ncitekey: zq_seed_after\ntitle: After\n---\nNotes."))
      )
      val _ = loaded(
        corpus.write(
          Key("md/zqfig2001_tell/figures/refused.png"),
          Content.ofVector(Bytes.vector(figure(Name("refused.png"), 1).bytes))
        )
      )
      val measure = new NewFigure.Measure:
        def file(name: Name, bytes: Bytes): NewFigure.File = NewFigure.File(name, bytes, None, None)
      val seed =
        NoteSeed(corpus, NoteFiles(corpus, NoteYaml(), measure, Bytes.Limit(1024L)), world.notes, world.sources)
      val report = loaded(seed.run(directory, NoteFiles.Overwrite.Replace, creator))
      assertEquals(report.notes.size, 2)
      assert(report.notes.head.outcome.isLeft)
      assert(report.notes.last.outcome.isRight)
      assertEquals(loaded(world.sources.get(key)), before)
      assertEquals(figures(world), Vector.empty)
      assertEquals(loaded(world.sources.get(Citekey("zq_seed_after"))).title, Source.Title("After"))
    }

  test("a source note publishes its normalized body and additive figures in one shared operation"):
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val existing = figure(Name("existing.png"), 1)
      val incoming = figure(Name("a-b.png"), 2)
      val _ = loaded(world.assets.addFigures(source, Vector(existing), creator))
      val before = loaded(world.assets.detail(source, existing.name))
      val corpus = Files.inMemory(Location.Scratch)
      val path = Key("wiki/sources/zqfig2001_tell.md")
      val _ = loaded(
        corpus.write(
          path,
          Content.utf8("---\ntitle: Imported note\nmd_path: md/converted/paper.md\n---\nSource notes.")
        )
      )
      val _ =
        loaded(corpus.write(Key("md/converted/paper.md"), Content.utf8("# Imported note\n![Map](figures/a%20b.png)\n")))
      val _ = loaded(corpus.write(Key("md/converted/figures/a b.png"), Content.ofVector(Bytes.vector(incoming.bytes))))
      val measure = new NewFigure.Measure:
        def file(name: Name, bytes: Bytes): NewFigure.File =
          NewFigure.File(name, bytes, incoming.width, incoming.height)
      val seed =
        NoteSeed(corpus, NoteFiles(corpus, NoteYaml(), measure, Bytes.Limit(1024L)), world.notes, world.sources)
      val report = loaded(seed.run(path.parent, NoteFiles.Overwrite.Replace, creator))
      assertEquals(report.notes.map(_.note), Vector(path))
      val written = loaded(report.notes.head.outcome)
      val current = loaded(world.sources.get(key))
      assertEquals(written, Import.Done.Written(current))
      assertEquals(current.title, Source.Title("Imported note"))
      assertEquals(loaded(world.sources.scan(key)), Some(Body.Text("![Map](assets/a-b.png)")))
      assertEquals(loaded(world.assets.detail(source, incoming.name)).figure.bytes, incoming.bytes)
      assertEquals(loaded(world.assets.detail(source, existing.name)), before)
      val format = NoteYaml()
      val text = format.written(SourceNote.of(current, Vector.empty, Vector.empty))
      val roundTrip = format.read(text).getOrElse(fail("the exported note did not parse"))
      val planned = loaded(roundTrip.imported(text, None, loaded(world.sources.scan(key)), None))
      val _ = loaded(world.notes.publish(NoteImportService.Prepared(planned, Vector(incoming)), creator))
      assertEquals(figures(world).map(_.figure.name).toSet, Set(existing.name, incoming.name))
      assertEquals(loaded(world.sources.scan(key)), Some(Body.Text("![Map](assets/a-b.png)")))
    }

  test("a stale source note skips its metadata, body and figure publication together"):
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val before = loaded(world.sources.get(key))
      val planned = importedNote(Vector(figure(Name("skipped.png"), 1)), Some(Import.Edited(0L)))
      assertEquals(world.notes.publish(planned, creator), Right(Import.Done.Skipped(key)))
      assertEquals(loaded(world.sources.get(key)), before)
      assertEquals(loaded(world.sources.scan(key)), None)
      assertEquals(figures(world), Vector.empty)
    }

  test("a new source and its note figures become visible through their owners in the same transaction"):
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val created = Citekey("zq_note_created")
      val incoming = figure(Name("a-b.png"), 2)
      val planned = importedNote(Vector(incoming)).modify(_.source.citekey).setTo(created)
      val written = loaded(world.notes.publish(planned, creator))
      assertEquals(written, Import.Done.Written(loaded(world.sources.get(created))))
      assertEquals(loaded(world.sources.scan(created)), Some(Body.Text("![Map](assets/a-b.png)")))
      assertEquals(loaded(world.assets.detail(Asset.Source.lift.carried(created), incoming.name)).figure, incoming)
    }

  test("a refused source-note figure write rolls back its imported metadata and normalized body"):
    admitted(refusing = true) { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val before = loaded(world.sources.get(key))
      assert(world.notes.publish(importedNote(Vector(figure(Name("refused.png"), 1))), creator).isLeft)
      assertEquals(loaded(world.sources.get(key)), before)
      assertEquals(loaded(world.sources.scan(key)), None)
      assertEquals(figures(world), Vector.empty)
    }

  test("source-note publication joins an enclosing transaction and an empty batch preserves figures"):
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val existing = figure(Name("existing.png"), 1)
      val _ = loaded(world.assets.addFigures(source, Vector(existing), creator))
      val before = loaded(world.sources.get(key))
      val stored = figures(world)
      val refused = NonEmptyVector.one(Asset.Problem.MissingSource(Asset.Source("missing")))
      val result = world.transactions.atomically {
        world.notes.publish(importedNote(Vector(figure(Name("tentative.png"), 2))), creator).flatMap(_ => Left(refused))
      }
      assertEquals(result, Left(refused))
      assertEquals(loaded(world.sources.get(key)), before)
      assertEquals(loaded(world.sources.scan(key)), None)
      assertEquals(figures(world), stored)
      val _ = loaded(world.notes.publish(importedNote(Vector.empty), creator))
      assertEquals(figures(world), stored)
    }

  private def acquired(
      world: World,
      fetch: OpenLibrary.Fetch^,
      mode: OpenLibraryService.Mode = OpenLibraryService.Mode.Apply
  )(using Granted.MediaWrite): OpenLibraryService.Result =
    loaded(world.openLibrary.acquire(source, Vector(CoverChoice.Isbn("978-1-234567-89-0")), None, mode, creator, fetch))

  test("Open Library preview and unusable identifiers perform no acquisition or checkpoint writes"):
    admitted() { world =>
      val fetch = RemoteCover(Right(OpenLibrary.Download.Picture(remotePicture)))
      acquired(world, fetch, OpenLibraryService.Mode.Preview) match
        case OpenLibraryService.Result.Preview(key) => assertEquals(key, remoteKey)
        case OpenLibraryService.Result.Stored(_) | OpenLibraryService.Result.Skipped(_) |
            OpenLibraryService.Result.Failed(_) =>
          fail("expected a preview")
      val missing = loaded(
        world.openLibrary
          .acquire(source, Vector(CoverChoice.Isbn("bad")), None, OpenLibraryService.Mode.Apply, creator, fetch)
      )
      missing match
        case OpenLibraryService.Result.Skipped(reason) => assertEquals(reason, OpenLibrary.Reason.NoKey)
        case OpenLibraryService.Result.Stored(_) | OpenLibraryService.Result.Preview(_) |
            OpenLibraryService.Result.Failed(_) =>
          fail("expected unusable identifiers to be skipped")
      assertEquals(fetch.keys, Vector.empty)
      assertEquals(loaded(world.imports.checks(Asset.Provider("open-library"))), Vector.empty)
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), None)
    }

  test("Open Library publishes the local cover, property and checkpoint atomically and refreshes its identity"):
    admitted() { world =>
      val _ = loaded(world.assets.addFigures(source, Vector(figure(Name("illustration.png"), 1)), creator))
      val original = figures(world).head
      val _ = loaded(world.displays.setSourcePicture(source, original.uid, MediaRole.Illustration, None, creator))
      val fetch = RemoteCover(Right(OpenLibrary.Download.Picture(remotePicture)))
      val stored = acquired(world, fetch) match
        case OpenLibraryService.Result.Stored(asset) => asset
        case OpenLibraryService.Result.Preview(_) | OpenLibraryService.Result.Skipped(_) |
            OpenLibraryService.Result.Failed(_) =>
          fail("expected a stored cover")
      assertEquals(stored.figure, remotePicture.figure)
      assertEquals(stored.thumbnail, remotePicture.thumbnail)
      assertEquals(stored.geometry, None)
      assertEquals(stored.period, Asset.Period.open)
      assertEquals(stored.rights.statement, None)
      assertEquals(stored.rights.credit, Some(Attribution.Credit("Cover: Open Library")))
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), Some(stored))
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Illustration)), Some(original))
      val links = loaded(world.displays.links(stored.uid))
      assert(
        links.exists(link => link.asset == stored.uid && link.property.contains(DisplayedPicture.Property("isbn")))
      )
      assertEquals(
        loaded(world.imports.checks(Asset.Provider("open-library"))).map(_.found),
        Vector(ImportCheck.Count(1))
      )
      acquired(world, fetch) match
        case OpenLibraryService.Result.Stored(again) => assertEquals(again.uid, stored.uid)
        case OpenLibraryService.Result.Preview(_) | OpenLibraryService.Result.Skipped(_) |
            OpenLibraryService.Result.Failed(_) =>
          fail("expected a refreshed cover")
      assertEquals(fetch.keys, Vector(remoteKey, remoteKey))
    }

  test("missing and failed Open Library covers retain existing selections and record zero-result checkpoints"):
    admitted() { world =>
      val prior = acquired(world, RemoteCover(Right(OpenLibrary.Download.Picture(remotePicture)))) match
        case OpenLibraryService.Result.Stored(asset) => asset
        case OpenLibraryService.Result.Preview(_) | OpenLibraryService.Result.Skipped(_) |
            OpenLibraryService.Result.Failed(_) =>
          fail("expected the initial cover")
      acquired(world, RemoteCover(Right(OpenLibrary.Download.Skipped(OpenLibrary.Reason.Missing)))) match
        case OpenLibraryService.Result.Skipped(reason) => assertEquals(reason, OpenLibrary.Reason.Missing)
        case OpenLibraryService.Result.Stored(_) | OpenLibraryService.Result.Preview(_) |
            OpenLibraryService.Result.Failed(_) =>
          fail("expected a missing cover")
      assertEquals(
        loaded(world.imports.checks(Asset.Provider("open-library"))).map(_.found),
        Vector(ImportCheck.Count(0))
      )
      val problems = NonEmptyVector.one(CoverService.Problem.NotImage)
      acquired(world, RemoteCover(Left(problems))) match
        case OpenLibraryService.Result.Failed(found) => assertEquals(found, problems)
        case OpenLibraryService.Result.Preview(_) | OpenLibraryService.Result.Skipped(_) |
            OpenLibraryService.Result.Stored(_) =>
          fail("expected a failed acquisition")
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), Some(prior))
      assertEquals(
        loaded(world.imports.checks(Asset.Provider("open-library"))).map(_.found),
        Vector(ImportCheck.Count(0))
      )
    }

  test("an oversized bounded cover is skipped and retains existing bytes and selection with a zero checkpoint"):
    admitted() { world =>
      val prior = acquired(world, RemoteCover(Right(OpenLibrary.Download.Picture(remotePicture)))) match
        case OpenLibraryService.Result.Stored(asset) => asset
        case other @ (OpenLibraryService.Result.Preview(_) | OpenLibraryService.Result.Skipped(_) |
            OpenLibraryService.Result.Failed(_)) =>
          fail(other.toString)
      val calls = AtomicReference(Vector.empty[String])
      val http = Http.scripted { request =>
        val _ = calls.updateAndGet(_ :+ request.url.shown)
        Right(Response(Status(200), Vector.empty, Content.from(Vector.fill[Byte](1025)(1).iterator)))
      }
      val waiting = new MediaHttp.Wait:
        def pause(period: Duration): Unit = Assertions.fail("an oversized cover must not retry")
      val remote = CoverFiles.Remote(
        OpenLibrary.Settings(
          OpenLibrary.BaseUrl("https://covers.example.test"),
          OpenLibrary.BaseUrl("https://pages.example.test"),
          OpenLibrary.Size("L"),
          OpenLibrary.Size("M")
        ),
        Bytes.Limit(1024L),
        MediaHttp(
          http,
          MediaRequests(
            MediaRequests.Interval(0L),
            Client.Seconds(30L),
            MediaRequests.Attempt(5),
            MediaRequests.Seconds(60L),
            MediaRequests.Redirects(5)
          ),
          TestLibraryDefaults.clock,
          waiting
        )
      )
      acquired(world, remote) match
        case OpenLibraryService.Result.Skipped(reason) => assertEquals(reason, OpenLibrary.Reason.DownloadLimit)
        case other @ (OpenLibraryService.Result.Preview(_) | OpenLibraryService.Result.Stored(_) |
            OpenLibraryService.Result.Failed(_)) =>
          fail(other.toString)
      assertEquals(calls.get(), Vector("https://covers.example.test/b/isbn/9781234567890-L.jpg?default=false"))
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), Some(prior))
      assertEquals(
        loaded(world.pictures.known(Asset.Provider("open-library"), Vector(remotePicture.key))).values
          .map(_.revision)
          .toVector,
        Vector(prior.revision)
      )
      assertEquals(
        loaded(world.imports.checks(Asset.Provider("open-library"))).map(_.found),
        Vector(ImportCheck.Count(0))
      )
    }

  test("an enclosing shared transaction rolls back Open Library bytes, selection and checkpoint"):
    admitted() { world =>
      val fetch = RemoteCover(Right(OpenLibrary.Download.Picture(remotePicture)))
      val result = world.transactions.atomically {
        val _ = acquired(world, fetch)
        Left(NonEmptyVector.one(CoverService.Problem.NotImage))
      }
      assert(result.isLeft)
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), None)
      assertEquals(loaded(world.pictures.known(remotePicture.provider, Vector(remotePicture.key))), Map.empty)
      assertEquals(loaded(world.imports.checks(Asset.Provider("open-library"))), Vector.empty)
    }

  test("a concurrent Open Library refresh refuses stale downloaded bytes without publishing a checkpoint"):
    admitted() { world =>
      val race = Race(world.pictures, Granted.MediaWrite(Principal.Local))
      val fetch = new OpenLibrary.Fetch:
        def picture(key: CoverChoice.Key): Either[Problems, OpenLibrary.Download] =
          val _ = race.pictures.save(remotePicture, PictureTarget.Source(source), None, creator)(using race.authority)
          Right(OpenLibrary.Download.Picture(remotePicture))
      assert(
        world.openLibrary
          .acquire(
            source,
            Vector(CoverChoice.Isbn("9781234567890")),
            None,
            OpenLibraryService.Mode.Apply,
            creator,
            fetch
          )
          .isLeft
      )
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), None)
      assertEquals(loaded(world.imports.checks(Asset.Provider("open-library"))), Vector.empty)
      assertEquals(loaded(world.pictures.known(remotePicture.provider, Vector(remotePicture.key))).size, 1)
    }

  test("Open Library uses a normalized OCLC only after every ISBN is unusable"):
    admitted() { world =>
      val fetch = RemoteCover(Right(OpenLibrary.Download.Picture(remotePicture)))
      val result = loaded(
        world.openLibrary.acquire(
          source,
          Vector(CoverChoice.Isbn("not an ISBN")),
          Some(CoverChoice.Oclc("(OCoLC)00042")),
          OpenLibraryService.Mode.Preview,
          creator,
          fetch
        )
      )
      result match
        case OpenLibraryService.Result.Preview(key) => assertEquals(key, CoverChoice.Key.Oclc(CoverChoice.Oclc("42")))
        case OpenLibraryService.Result.Stored(_) | OpenLibraryService.Result.Skipped(_) |
            OpenLibraryService.Result.Failed(_) =>
          fail("expected an OCLC preview")
      assertEquals(fetch.keys, Vector.empty)
    }

  test("a refused checkpoint rolls back the acquired Open Library picture and cover selection"):
    admitted() { world =>
      val fetch = RemoteCover(Right(OpenLibrary.Download.Picture(remotePicture)))
      val checkpoint = new ImportService:
        def checks(provider: Asset.Provider): Either[Problems, Vector[ImportCheck]] = world.imports.checks(provider)
        def checkedProviders: Either[Problems, Vector[(Asset.Provider, ImportCheck.Targets)]] =
          world.imports.checkedProviders
        def checked(
            provider: Asset.Provider,
            target: PictureTarget,
            found: ImportCheck.Count,
            qid: Option[ImportCheck.Qid],
            creator: Creator
        )(using Granted.MediaWrite): Either[Problems, Unit] =
          world.imports
            .checked(provider, target, found, qid, creator)
            .flatMap(_ => Left(NonEmptyVector.one(CoverService.Problem.NotImage)))
      val service = OpenLibraryService(world.transactions, world.assets, world.pictures, world.displays, checkpoint)
      assert(
        service
          .acquire(
            source,
            Vector(CoverChoice.Isbn("9781234567890")),
            None,
            OpenLibraryService.Mode.Apply,
            creator,
            fetch
          )
          .isLeft
      )
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), None)
      assertEquals(loaded(world.pictures.known(remotePicture.provider, Vector(remotePicture.key))), Map.empty)
      assertEquals(loaded(world.imports.checks(Asset.Provider("open-library"))), Vector.empty)
    }

  private def calibre(world: World, feed: LocalCollection): CalibreCover^ =
    val plugin = Plugin.Info(Plugin.Info.Id("calibre"), Plugin.Info.Version("fixture"), Plugin.Spi.current)
    val generation = PluginSet.empty
      .modify(_.plugins)
      .setTo(Vector(PluginSet.Entry(plugin, PluginSet.Status.Registered)))
      .modify(_.collections)
      .setTo(Vector(Staged.Contribution(plugin.id, Registry.Id("calibre"), feed)))
    CalibreCover(
      generation,
      Guarded(Duration.ofSeconds(5L), TestLibraryDefaults.clock, ProviderCalled.Journal.none),
      world.sources,
      world.cover,
      world.transactions
    )

  private def coverCopy: SourceFetcher.File = SourceFetcher.File(
    SourceFetcher.File.Source("Calibre fixture"),
    None,
    SourceFetcher.File.Bytes
      .of(Content.ofVector(Vector[Byte](0x89.toByte, 'P'.toByte, 'N'.toByte, 'G'.toByte, 1)).toBytes),
    SourceFetcher.File.Extension("png"),
    None
  )

  test("Calibre cover acquisition uses the retained guarded collection and the local-cover publisher"):
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val _ = loaded(world.sources.put(key, written.modify(_.calibre).setTo(Some(Source.CalibreId("42"))), creator))
      val feed = LocalCollection(Right(Some(coverCopy)))
      val service = calibre(world, feed)
      val files = CoverFiles(Bytes.Limit(1024L), unavailable)
      val stored = loaded(service.store(source, creator, files)).getOrElse(fail("no cover"))
      assertEquals(stored.figure.name, Name("cover-calibre-42.png"))
      assertEquals(stored.rights.statement, None)
      assertEquals(stored.geometry, None)
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), Some(stored))
      assertEquals(loaded(service.store(source, creator, files)).map(_.uid), Some(stored.uid))
      assertEquals(feed.ids, Vector(SourceCollection.Id("42"), SourceCollection.Id("42")))
    }

  test("source cover previews prefer the guarded Calibre cover without preparing or publishing image bytes"):
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val _ = loaded(world.sources.put(key, written.modify(_.calibre).setTo(Some(Source.CalibreId("42"))), creator))
      val feed = LocalCollection(Right(Some(coverCopy)))
      val files = new CoverService.Files:
        def prepare(key: Asset.Key, bytes: Bytes): Either[Problems, ProviderAsset] = fail("preview prepared a cover")
        def thumbnail(key: Asset.Key, figure: NewFigure): Option[NewFigure] = fail("preview made a thumbnail")
      val remote = RemoteCover(Right(OpenLibrary.Download.Picture(remotePicture)))
      loaded(
        world.sourcePictures.cover(
          source,
          Vector(CoverChoice.Isbn("9781234567890")),
          None,
          OpenLibraryService.Mode.Preview,
          creator,
          calibre(world, feed),
          files,
          remote
        )
      ) match
        case SourcePictures.Result.Preview(pick) =>
          assertEquals(pick, CoverChoice.Pick.Calibre(CoverChoice.Local("42")))
        case other @ (SourcePictures.Result.Stored(_) | SourcePictures.Result.Skipped(_) |
            SourcePictures.Result.LocalSkipped(_) | SourcePictures.Result.Failed(_)) =>
          fail(other.toString)
      assertEquals(feed.ids, Vector(SourceCollection.Id("42")))
      assertEquals(remote.keys, Vector.empty)
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), None)
      assertEquals(loaded(world.imports.checks(Asset.Provider("open-library"))), Vector.empty)
    }

  test("source cover applies prefer Calibre and do not request or checkpoint the remote fallback"):
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val _ = loaded(world.sources.put(key, written.modify(_.calibre).setTo(Some(Source.CalibreId("42"))), creator))
      val feed = LocalCollection(Right(Some(coverCopy)))
      val remote = RemoteCover(Right(OpenLibrary.Download.Picture(remotePicture)))
      loaded(
        world.sourcePictures.cover(
          source,
          Vector(CoverChoice.Isbn("9781234567890")),
          None,
          OpenLibraryService.Mode.Apply,
          creator,
          calibre(world, feed),
          CoverFiles(Bytes.Limit(1024L), unavailable),
          remote
        )
      ) match
        case SourcePictures.Result.Stored(asset) =>
          assertEquals(asset.figure.name, Name("cover-calibre-42.png"))
          assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), Some(asset))
        case other @ (SourcePictures.Result.Preview(_) | SourcePictures.Result.Skipped(_) |
            SourcePictures.Result.LocalSkipped(_) | SourcePictures.Result.Failed(_)) =>
          fail(other.toString)
      assertEquals(feed.ids, Vector(SourceCollection.Id("42")))
      assertEquals(remote.keys, Vector.empty)
      assertEquals(loaded(world.imports.checks(Asset.Provider("open-library"))), Vector.empty)
    }

  test("a missing Calibre cover falls back to normalized Open Library keys and publishes one remote checkpoint"):
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val _ = loaded(world.sources.put(key, written.modify(_.calibre).setTo(Some(Source.CalibreId("42"))), creator))
      val feed = LocalCollection(Right(None))
      val remote = RemoteCover(Right(OpenLibrary.Download.Picture(remotePicture)))
      loaded(
        world.sourcePictures.cover(
          source,
          Vector(CoverChoice.Isbn("978-1-234567-89-0")),
          Some(CoverChoice.Oclc("00042")),
          OpenLibraryService.Mode.Apply,
          creator,
          calibre(world, feed),
          CoverFiles(Bytes.Limit(1024L), unavailable),
          remote
        )
      ) match
        case SourcePictures.Result.Stored(asset) =>
          assertEquals(asset.figure, remotePicture.figure)
          assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), Some(asset))
        case other @ (SourcePictures.Result.Preview(_) | SourcePictures.Result.Skipped(_) |
            SourcePictures.Result.LocalSkipped(_) | SourcePictures.Result.Failed(_)) =>
          fail(other.toString)
      assertEquals(feed.ids, Vector(SourceCollection.Id("42")))
      assertEquals(remote.keys, Vector(remoteKey))
      assertEquals(
        loaded(world.imports.checks(Asset.Provider("open-library"))).map(_.found),
        Vector(ImportCheck.Count(1))
      )
    }

  test("a missing local id previews the OCLC fallback without either acquisition"):
    admitted() { world =>
      val feed = LocalCollection(Right(Some(coverCopy)))
      val remote = RemoteCover(Right(OpenLibrary.Download.Picture(remotePicture)))
      loaded(
        world.sourcePictures.cover(
          source,
          Vector(CoverChoice.Isbn("invalid")),
          Some(CoverChoice.Oclc("00042")),
          OpenLibraryService.Mode.Preview,
          creator,
          calibre(world, feed),
          CoverFiles(Bytes.Limit(1024L), unavailable),
          remote
        )
      ) match
        case SourcePictures.Result.Preview(pick) =>
          assertEquals(pick, CoverChoice.Pick.OpenLibrary(CoverChoice.Key.Oclc(CoverChoice.Oclc("42"))))
        case other @ (SourcePictures.Result.Stored(_) | SourcePictures.Result.Skipped(_) |
            SourcePictures.Result.LocalSkipped(_) | SourcePictures.Result.Failed(_)) =>
          fail(other.toString)
      assertEquals(feed.ids, Vector.empty)
      assertEquals(remote.keys, Vector.empty)
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), None)
      assertEquals(loaded(world.imports.checks(Asset.Provider("open-library"))), Vector.empty)
    }

  test("single-source cover selection uses the same exact numeric Calibre-id rule as batch candidates"):
    Vector(Source.CalibreId(" 42 "), Source.CalibreId("١٢")).foreach { id =>
      admitted() { world =>
        given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
        val _ = loaded(world.sources.put(key, written.modify(_.calibre).setTo(Some(id)), creator))
        val feed = LocalCollection(Right(Some(coverCopy)))
        val remote = RemoteCover(Right(OpenLibrary.Download.Picture(remotePicture)))
        loaded(
          world.sourcePictures.cover(
            source,
            Vector(CoverChoice.Isbn("9781234567890")),
            None,
            OpenLibraryService.Mode.Preview,
            creator,
            calibre(world, feed),
            CoverFiles(Bytes.Limit(1024L), unavailable),
            remote
          )
        ) match
          case SourcePictures.Result.Preview(pick) => assertEquals(pick, CoverChoice.Pick.OpenLibrary(remoteKey))
          case other @ (SourcePictures.Result.Stored(_) | SourcePictures.Result.Skipped(_) |
              SourcePictures.Result.LocalSkipped(_) | SourcePictures.Result.Failed(_)) =>
            fail(other.toString)
        assertEquals(feed.ids, Vector.empty)
        assertEquals(feed.metadataIds, Vector.empty)
        assertEquals(remote.keys, Vector.empty)
        assertEquals(loaded(world.imports.checks(Asset.Provider("open-library"))), Vector.empty)
      }
    }

  test("a local cover refusal stops the source cover action instead of acquiring a remote substitute"):
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val _ = loaded(world.sources.put(key, written.modify(_.calibre).setTo(Some(Source.CalibreId("42"))), creator))
      val feed = LocalCollection(Left(Plugin.Failure.Invalid(Plugin.Failure.Field("cover"))))
      val remote = RemoteCover(Right(OpenLibrary.Download.Picture(remotePicture)))
      assert(
        world.sourcePictures
          .cover(
            source,
            Vector(CoverChoice.Isbn("9781234567890")),
            None,
            OpenLibraryService.Mode.Apply,
            creator,
            calibre(world, feed),
            CoverFiles(Bytes.Limit(1024L), unavailable),
            remote
          )
          .isLeft
      )
      assertEquals(remote.keys, Vector.empty)
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), None)
      assertEquals(loaded(world.imports.checks(Asset.Provider("open-library"))), Vector.empty)
    }

  test("source cover admission refuses a missing source before asking either provider"):
    admitted() { world =>
      val feed = LocalCollection(Right(Some(coverCopy)))
      val remote = RemoteCover(Right(OpenLibrary.Download.Picture(remotePicture)))
      assert(
        world.sourcePictures
          .cover(
            Asset.Source("missing"),
            Vector(CoverChoice.Isbn("9781234567890")),
            None,
            OpenLibraryService.Mode.Apply,
            creator,
            calibre(world, feed),
            CoverFiles(Bytes.Limit(1024L), unavailable),
            remote
          )
          .isLeft
      )
      assertEquals(feed.ids, Vector.empty)
      assertEquals(remote.keys, Vector.empty)
    }

  test("a missing local cover uses the retained collection's ISBN before the source fallback keys"):
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val _ = loaded(world.sources.put(key, written.modify(_.calibre).setTo(Some(Source.CalibreId("42"))), creator))
      val metadata = collectionItem(isbn = Some(SourceCollection.Value("978-1-234567-89-0")), oclc = None)
      val feed = LocalCollection(Right(None), Right(Some(metadata)))
      val remote = RemoteCover(Right(OpenLibrary.Download.Picture(remotePicture)))
      loaded(
        world.sourcePictures.cover(
          source,
          Vector(CoverChoice.Isbn("9780000000009")),
          None,
          OpenLibraryService.Mode.Apply,
          creator,
          calibre(world, feed),
          CoverFiles(Bytes.Limit(1024L), unavailable),
          remote
        )
      ) match
        case SourcePictures.Result.Stored(asset) => assertEquals(asset.figure, remotePicture.figure)
        case other @ (SourcePictures.Result.Preview(_) | SourcePictures.Result.Skipped(_) |
            SourcePictures.Result.LocalSkipped(_) | SourcePictures.Result.Failed(_)) =>
          fail(other.toString)
      assertEquals(feed.metadataIds, Vector(SourceCollection.Id("42")))
      assertEquals(remote.keys, Vector(remoteKey))
      assertEquals(
        loaded(world.imports.checks(Asset.Provider("open-library"))).map(_.found),
        Vector(ImportCheck.Count(1))
      )
    }

  test("missing Calibre books and covers retain their distinct skips without remote traffic or writes"):
    val cases = Vector(
      None -> SourcePictures.Local.Reason.MissingBook,
      Some(collectionItem(isbn = None, oclc = None)) -> SourcePictures.Local.Reason.MissingCover
    )
    cases.foreach { (metadata, expected) =>
      admitted() { world =>
        given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
        val _ = loaded(world.sources.put(key, written.modify(_.calibre).setTo(Some(Source.CalibreId("42"))), creator))
        val before = loaded(world.sources.get(key))
        val feed = LocalCollection(Right(None), Right(metadata))
        val remote = RemoteCover(Right(OpenLibrary.Download.Picture(remotePicture)))
        Vector(OpenLibraryService.Mode.Preview, OpenLibraryService.Mode.Apply).foreach { mode =>
          loaded(
            world.sourcePictures.cover(
              source,
              Vector.empty,
              None,
              mode,
              creator,
              calibre(world, feed),
              CoverFiles(Bytes.Limit(1024L), unavailable),
              remote
            )
          ) match
            case SourcePictures.Result.LocalSkipped(reason) => assertEquals(reason, expected)
            case other @ (SourcePictures.Result.Preview(_) | SourcePictures.Result.Stored(_) |
                SourcePictures.Result.Skipped(_) | SourcePictures.Result.Failed(_)) =>
              fail(other.toString)
        }
        assertEquals(remote.keys, Vector.empty)
        assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), None)
        assertEquals(loaded(world.imports.checks(Asset.Provider("open-library"))), Vector.empty)
        assertEquals(loaded(world.sources.get(key)), before)
      }
    }

  test("a missing Calibre book can still use source identifiers and retain remote results"):
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val _ = loaded(world.sources.put(key, written.modify(_.calibre).setTo(Some(Source.CalibreId("42"))), creator))
      val feed = LocalCollection(Right(None), Right(None))
      val remote = RemoteCover(Right(OpenLibrary.Download.Picture(remotePicture)))
      loaded(
        world.sourcePictures.cover(
          source,
          Vector(CoverChoice.Isbn("9781234567890")),
          None,
          OpenLibraryService.Mode.Preview,
          creator,
          calibre(world, feed),
          CoverFiles(Bytes.Limit(1024L), unavailable),
          remote
        )
      ) match
        case SourcePictures.Result.Preview(pick) => assertEquals(pick, CoverChoice.Pick.OpenLibrary(remoteKey))
        case other @ (SourcePictures.Result.Stored(_) | SourcePictures.Result.Skipped(_) |
            SourcePictures.Result.LocalSkipped(_) | SourcePictures.Result.Failed(_)) =>
          fail(other.toString)
      loaded(
        world.sourcePictures.cover(
          source,
          Vector(CoverChoice.Isbn("9781234567890")),
          None,
          OpenLibraryService.Mode.Apply,
          creator,
          calibre(world, feed),
          CoverFiles(Bytes.Limit(1024L), unavailable),
          remote
        )
      ) match
        case SourcePictures.Result.Stored(asset) => assertEquals(asset.figure, remotePicture.figure)
        case other @ (SourcePictures.Result.Preview(_) | SourcePictures.Result.Skipped(_) |
            SourcePictures.Result.LocalSkipped(_) | SourcePictures.Result.Failed(_)) =>
          fail(other.toString)
      val missing = RemoteCover(Right(OpenLibrary.Download.Skipped(OpenLibrary.Reason.Missing)))
      loaded(
        world.sourcePictures.cover(
          source,
          Vector(CoverChoice.Isbn("9781234567890")),
          None,
          OpenLibraryService.Mode.Apply,
          creator,
          calibre(world, feed),
          CoverFiles(Bytes.Limit(1024L), unavailable),
          missing
        )
      ) match
        case SourcePictures.Result.Skipped(reason) => assertEquals(reason, OpenLibrary.Reason.Missing)
        case other @ (SourcePictures.Result.Preview(_) | SourcePictures.Result.Stored(_) |
            SourcePictures.Result.LocalSkipped(_) | SourcePictures.Result.Failed(_)) =>
          fail(other.toString)
      val failed = RemoteCover(Left(NonEmptyVector.one(CoverService.Problem.NotImage)))
      loaded(
        world.sourcePictures.cover(
          source,
          Vector(CoverChoice.Isbn("9781234567890")),
          None,
          OpenLibraryService.Mode.Apply,
          creator,
          calibre(world, feed),
          CoverFiles(Bytes.Limit(1024L), unavailable),
          failed
        )
      ) match
        case SourcePictures.Result.Failed(problems) =>
          assertEquals(problems.toVector, Vector(CoverService.Problem.NotImage))
        case other @ (SourcePictures.Result.Preview(_) | SourcePictures.Result.Stored(_) |
            SourcePictures.Result.Skipped(_) | SourcePictures.Result.LocalSkipped(_)) =>
          fail(other.toString)
      assertEquals(remote.keys, Vector(remoteKey))
      assertEquals(missing.keys, Vector(remoteKey))
      assertEquals(failed.keys, Vector(remoteKey))
    }

  test("a missing local cover previews the collection's OCLC after unusable ISBNs without remote I/O"):
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val _ = loaded(world.sources.put(key, written.modify(_.calibre).setTo(Some(Source.CalibreId("42"))), creator))
      val metadata = collectionItem(
        isbn = Some(SourceCollection.Value("invalid")),
        oclc = Some(SourceCollection.Value("(OCoLC)00042"))
      )
      val feed = LocalCollection(Right(None), Right(Some(metadata)))
      val remote = RemoteCover(Right(OpenLibrary.Download.Picture(remotePicture)))
      loaded(
        world.sourcePictures.cover(
          source,
          Vector.empty,
          Some(CoverChoice.Oclc("73")),
          OpenLibraryService.Mode.Preview,
          creator,
          calibre(world, feed),
          CoverFiles(Bytes.Limit(1024L), unavailable),
          remote
        )
      ) match
        case SourcePictures.Result.Preview(pick) =>
          assertEquals(pick, CoverChoice.Pick.OpenLibrary(CoverChoice.Key.Oclc(CoverChoice.Oclc("42"))))
        case other @ (SourcePictures.Result.Stored(_) | SourcePictures.Result.Skipped(_) |
            SourcePictures.Result.LocalSkipped(_) | SourcePictures.Result.Failed(_)) =>
          fail(other.toString)
      assertEquals(feed.metadataIds, Vector(SourceCollection.Id("42")))
      assertEquals(remote.keys, Vector.empty)
      assertEquals(loaded(world.imports.checks(Asset.Provider("open-library"))), Vector.empty)
    }

  test("collection metadata refusals stop fallback while an available local cover does not read metadata"):
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val _ = loaded(world.sources.put(key, written.modify(_.calibre).setTo(Some(Source.CalibreId("42"))), creator))
      val missing = LocalCollection(Right(None), Left(Plugin.Failure.NotFound))
      val remote = RemoteCover(Right(OpenLibrary.Download.Picture(remotePicture)))
      assert(
        world.sourcePictures
          .cover(
            source,
            Vector(CoverChoice.Isbn("9781234567890")),
            None,
            OpenLibraryService.Mode.Apply,
            creator,
            calibre(world, missing),
            CoverFiles(Bytes.Limit(1024L), unavailable),
            remote
          )
          .isLeft
      )
      assertEquals(missing.metadataIds, Vector(SourceCollection.Id("42")))
      assertEquals(remote.keys, Vector.empty)
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), None)
      val present = LocalCollection(Right(Some(coverCopy)), Left(Plugin.Failure.NotFound))
      loaded(
        world.sourcePictures.cover(
          source,
          Vector.empty,
          None,
          OpenLibraryService.Mode.Apply,
          creator,
          calibre(world, present),
          CoverFiles(Bytes.Limit(1024L), unavailable),
          remote
        )
      ) match
        case SourcePictures.Result.Stored(_) => ()
        case other @ (SourcePictures.Result.Preview(_) | SourcePictures.Result.Skipped(_) |
            SourcePictures.Result.LocalSkipped(_) | SourcePictures.Result.Failed(_)) =>
          fail(other.toString)
      assertEquals(present.metadataIds, Vector.empty)
      assertEquals(remote.keys, Vector.empty)
    }

  test("changing the Calibre link during fallback download refuses picture and zero-result checkpoint publication"):
    val downloads: Vector[Either[Problems, OpenLibrary.Download]] = Vector(
      Right(OpenLibrary.Download.Picture(remotePicture)),
      Right(OpenLibrary.Download.Skipped(OpenLibrary.Reason.Missing)),
      Left(NonEmptyVector.one(CoverService.Problem.NotImage))
    )
    downloads.foreach { downloaded =>
      admitted() { world =>
        given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
        val _ = loaded(world.sources.put(key, written.modify(_.calibre).setTo(Some(Source.CalibreId("42"))), creator))
        val race = IllustrationRace(world.sources, summon[Granted.LibraryWrite])
        val remote = new OpenLibrary.Fetch:
          def picture(key: CoverChoice.Key): Either[Problems, OpenLibrary.Download] =
            val _ = loaded(
              race.sources.put(
                AssetServiceContract.key,
                written.modify(_.calibre).setTo(Some(Source.CalibreId("43"))),
                creator
              )(using race.library)
            )
            downloaded
        val feed = LocalCollection(Right(None))
        assertEquals(
          world.sourcePictures.cover(
            source,
            Vector(CoverChoice.Isbn("9781234567890")),
            None,
            OpenLibraryService.Mode.Apply,
            creator,
            calibre(world, feed),
            CoverFiles(Bytes.Limit(1024L), unavailable),
            remote
          ),
          Left(NonEmptyVector.one(SourcePictures.Problem.Changed(source)))
        )
        assertEquals(loaded(world.sources.get(key)).calibre, Some(Source.CalibreId("43")))
        assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), None)
        assertEquals(loaded(world.imports.checks(Asset.Provider("open-library"))), Vector.empty)
        assertEquals(loaded(world.pictures.known(remotePicture.provider, Vector(remotePicture.key))), Map.empty)
      }
    }

  test("the actual Calibre collection reads a granted temporary cover and publishes no local path"):
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val _ = loaded(world.sources.put(key, written.modify(_.calibre).setTo(Some(Source.CalibreId("42"))), creator))
      val calls = AtomicReference(Vector.empty[Vector[Argument]])
      val result = loaded(Files.temporary(Location.Scratch) {
        val directory = summon[Files]
        val _ = loaded(directory.write(Key("metadata.db"), Content.utf8("")))
        val _ = loaded(
          directory.write(
            Key("cover.png"),
            Content.from(Vector[Byte](0x89.toByte, 'P'.toByte, 'N'.toByte, 'G'.toByte, 1).iterator)
          )
        )
        val reference =
          TestLibraryDefaults.bundled + s"\nhistmersion.plugins.calibre.library-path = \"${directory.path(Key.Root).shown}\"\n"
        val layers =
          Layers.of(reference, Layers.UserFile.none, Map.empty).fold(problems => fail(problems.toString), identity)
        val processes = Processes.scripted { (tool, arguments) =>
          Assertions.assertEquals(tool, Tool("calibredb"))
          val _ = calls.updateAndGet(_ :+ arguments)
          Right(
            Ran(
              ExitCode.Success,
              Content.utf8(
                """[{"id":42,"title":"Fixture cover","authors":"Synthetic Writer","formats":[],"cover":"cover.png"}]"""
              )
            )
          )
        }
        val guarded = Guarded(Duration.ofSeconds(5L), TestLibraryDefaults.clock, ProviderCalled.Journal.none)
        val generation =
          PluginHost(
            guarded,
            PluginLog(_, PluginBoot.Logged),
            TestLibraryDefaults.offline,
            processes,
            Ids(TestLibraryDefaults.clock, Random(211))
          ).generation(
            guarded.discover(getClass.getClassLoader),
            PluginsConfig.of(layers.resolved, Map.empty),
            PluginSet.empty,
            PluginSet.Rebuild.Everything
          )
        assertEquals(generation.status(Plugin.Info.Id("calibre")), Some(PluginSet.Status.Registered))
        CalibreCover(generation, guarded, world.sources, world.cover, world.transactions).store(
          source,
          creator,
          CoverFiles(Bytes.Limit(1024L), unavailable)
        )(using Granted.MediaWrite(Principal.Local))
      })
      val stored = loaded(result).getOrElse(fail("no Calibre cover"))
      assertEquals(stored.figure.name, Name("cover-calibre-42.png"))
      assertEquals(
        stored.origin,
        Asset.Origin.Provider(
          Asset.Provider("calibre"),
          Asset.Key("42"),
          page = Some(Asset.Url("calibre:book/42")),
          original = None
        )
      )
      assertEquals(calls.get().size, 1)
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), Some(stored))
    }

  test("Calibre acquisition leaves missing ids and missing covers available for the fallback"):
    admitted() { world =>
      val feed = LocalCollection(Right(None))
      val service = calibre(world, feed)
      val files = CoverFiles(Bytes.Limit(1024L), unavailable)
      assertEquals(loaded(service.store(source, creator, files)), None)
      assertEquals(feed.ids, Vector.empty)
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val _ = loaded(world.sources.put(key, written.modify(_.calibre).setTo(Some(Source.CalibreId("42"))), creator))
      assertEquals(loaded(service.store(source, creator, files)), None)
      assertEquals(feed.ids, Vector(SourceCollection.Id("42")))
      assertEquals(loaded(world.pictures.known(Asset.Provider("calibre"), Vector(Asset.Key("42")))), Map.empty)
    }

  test("a Calibre plugin refusal publishes no cover"):
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val _ = loaded(world.sources.put(key, written.modify(_.calibre).setTo(Some(Source.CalibreId("42"))), creator))
      val feed = LocalCollection(Left(Plugin.Failure.NotFound))
      val service = calibre(world, feed)
      assert(service.store(source, creator, CoverFiles(Bytes.Limit(1024L), unavailable)).isLeft)
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), None)
      assertEquals(loaded(world.pictures.known(Asset.Provider("calibre"), Vector(Asset.Key("42")))), Map.empty)
    }

  test("changing a source's Calibre id while preparing its thumbnail refuses stale publication"):
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val _ = loaded(world.sources.put(key, written.modify(_.calibre).setTo(Some(Source.CalibreId("42"))), creator))
      val feed = LocalCollection(Right(Some(coverCopy)))
      val service = calibre(world, feed)
      val race = IllustrationRace(world.sources, Granted.LibraryWrite(Principal.Local))
      val base = CoverFiles(Bytes.Limit(1024L), unavailable)
      val files = new CoverService.Files:
        def prepare(key: Asset.Key, bytes: Bytes): Either[Problems, ProviderAsset] = base.prepare(key, bytes)
        def thumbnail(id: Asset.Key, figure: NewFigure): Option[NewFigure] =
          val _ = loaded(
            race.sources.put(key, written.modify(_.calibre).setTo(Some(Source.CalibreId("43"))), creator)(using
              race.library
            )
          )
          None
      assert(service.store(source, creator, files).isLeft)
      assertEquals(loaded(world.sources.get(key)).calibre, Some(Source.CalibreId("43")))
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), None)
      assertEquals(loaded(world.pictures.known(Asset.Provider("calibre"), Vector(Asset.Key("42")))), Map.empty)
    }

  private def illustrationRules = FigurePick.Rules(
    FigurePick.Pixels(160),
    FigurePick.Area(40000L),
    FigurePick.Ratio(4.0),
    FigurePick.References(2),
    FigurePick.Page(6),
    FigurePick.Count(5)
  )

  private def fitting(name: Name, tag: Int): NewFigure =
    figure(name, tag)
      .modify(_.width)
      .setTo(Some(NewFigure.Width(400)))
      .modify(_.height)
      .setTo(Some(NewFigure.Height(300)))

  private def selected(selection: IllustrationService.Selection): Asset = selection match
    case IllustrationService.Selection.Selected(asset) => asset
    case IllustrationService.Selection.Skipped(_)      => fail("no illustration selected")

  private def unavailable: NewFigure.Thumbnails = new NewFigure.Thumbnails:
    def thumbnail(figure: NewFigure): Either[Problems, NewFigure] = Left(
      NonEmptyVector.one(CoverService.Problem.NotImage)
    )

  test("illustration previews rank converted body references without thumbnail work or writes"):
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val _ = loaded(
        world.assets
          .addFigures(source, Vector(fitting(Name("header.png"), 1), fitting(Name("fig-2-0.png"), 2)), creator)
      )
      val _ = loaded(
        world.sources.converted(
          key,
          Body.Text("assets/header.png assets/header.png assets/header.png assets/fig-2-0.png"),
          Source.Sha256("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"),
          creator
        )
      )
      val thumbnails = new NewFigure.Thumbnails:
        def thumbnail(figure: NewFigure): Either[Problems, NewFigure] = fail("preview called the converter")
      val before = figures(world)
      val picked = selected(
        loaded(
          world.illustrations.choose(source, IllustrationService.Mode.Preview, illustrationRules, creator, thumbnails)
        )
      )
      assertEquals(picked.figure.name, Name("fig-2-0.png"))
      assertEquals(figures(world), before)
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Illustration)), None)
    }

  test("illustrations select atomically with a thumbnail and retain a cover and existing thumbnails"):
    admitted() { world =>
      val service = world
      val cover = loaded(
        service.upload(
          source,
          Asset.Provider("calibre"),
          Asset.Key("42"),
          Bytes.from(Vector[Byte](0xff.toByte, 0xd8.toByte, 1)),
          creator
        )
      )
      val _ = loaded(
        world.assets.addFigures(source, Vector(fitting(Name("fig-1-0.png"), 1), figure(Name("old.png"), 2)), creator)
      )
      val previous = loaded(world.assets.detail(source, Name("old.png")))
      val _ = loaded(world.displays.setSourcePicture(source, previous.uid, MediaRole.Illustration, None, creator))
      val thumbnails = new NewFigure.Thumbnails:
        def thumbnail(figure: NewFigure): Either[Problems, NewFigure] =
          Right(figure.modify(_.bytes).setTo(Bytes.from(Vector[Byte](9, 8, 7))))
      val stored = selected(
        loaded(
          world.illustrations.choose(source, IllustrationService.Mode.Apply, illustrationRules, creator, thumbnails)
        )
      )
      assertEquals(stored.thumbnail.map(_.bytes), Some(Bytes.from(Vector[Byte](9, 8, 7))))
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Illustration)), Some(stored))
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), Some(cover))
      assertEquals(loaded(world.assets.show(previous.uid)), previous)
      val unexpected = new NewFigure.Thumbnails:
        def thumbnail(figure: NewFigure): Either[Problems, NewFigure] = fail("existing thumbnail was regenerated")
      assertEquals(
        selected(
          loaded(
            world.illustrations.choose(source, IllustrationService.Mode.Apply, illustrationRules, creator, unexpected)
          )
        ),
        stored
      )
    }

  test("a refused illustration thumbnail still selects its original-byte fallback"):
    admitted() { world =>
      val _ = loaded(world.assets.addFigures(source, Vector(fitting(Name("fit.png"), 1)), creator))
      val stored = selected(
        loaded(
          world.illustrations.choose(source, IllustrationService.Mode.Apply, illustrationRules, creator, unavailable)
        )
      )
      assertEquals(stored.thumbnail, None)
      assertEquals(loaded(world.pictures.thumbnail(stored.uid)), stored.figure)
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Illustration)), Some(stored))
    }

  test("illustrations distinguish absent figures and rejected figures without changing the prior choice"):
    admitted() { world =>
      assertEquals(
        loaded(
          world.illustrations.choose(source, IllustrationService.Mode.Apply, illustrationRules, creator, unavailable)
        ),
        IllustrationService.Selection.Skipped(IllustrationService.Reason.NoFigures)
      )
      val _ = loaded(world.assets.addFigures(source, Vector(figure(Name("unknown-size.png"), 1)), creator))
      val previous = loaded(world.assets.detail(source, Name("unknown-size.png")))
      val _ = loaded(world.displays.setSourcePicture(source, previous.uid, MediaRole.Illustration, None, creator))
      assertEquals(
        loaded(
          world.illustrations.choose(source, IllustrationService.Mode.Apply, illustrationRules, creator, unavailable)
        ),
        IllustrationService.Selection.Skipped(IllustrationService.Reason.NoFit)
      )
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Illustration)), Some(previous))
    }

  test("illustrations exclude nonimage conversion payloads even when their dimensions fit"):
    admitted() { world =>
      val binary = fitting(Name("attachment.bin"), 1).modify(_.mime).setTo(Mime("application/octet-stream"))
      val _ = loaded(world.assets.addFigures(source, Vector(binary), creator))
      assertEquals(
        loaded(
          world.illustrations.choose(source, IllustrationService.Mode.Preview, illustrationRules, creator, unavailable)
        ),
        IllustrationService.Selection.Skipped(IllustrationService.Reason.NoFigures)
      )
      val image = fitting(Name("image.png"), 2)
      val _ = loaded(world.assets.addFigures(source, Vector(image), creator))
      val chosen = selected(
        loaded(
          world.illustrations.choose(source, IllustrationService.Mode.Apply, illustrationRules, creator, unavailable)
        )
      )
      assertEquals(chosen.figure, image)
    }

  test("a surrounding shared transaction rolls back illustration choice and thumbnail bytes"):
    admitted() { world =>
      val _ = loaded(world.assets.addFigures(source, Vector(fitting(Name("fit.png"), 1)), creator))
      val before = figures(world)
      val thumbnails = new NewFigure.Thumbnails:
        def thumbnail(figure: NewFigure): Either[Problems, NewFigure] = Right(figure)
      val result = world.transactions.atomically {
        world.illustrations
          .choose(source, IllustrationService.Mode.Apply, illustrationRules, creator, thumbnails)
          .flatMap(_ => Left(NonEmptyVector.one(Asset.Problem.MissingSource(source))))
      }
      assert(result.isLeft)
      assertEquals(figures(world), before)
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Illustration)), None)
    }

  test("changing the converted body during thumbnail preparation refuses the stale choice"):
    admitted() { world =>
      val _ = loaded(
        world.assets
          .addFigures(source, Vector(fitting(Name("fig-1-0.png"), 1), fitting(Name("fig-2-0.png"), 2)), creator)
      )
      val race = IllustrationRace(world.sources, Granted.LibraryWrite(Principal.Local))
      val thumbnails = new NewFigure.Thumbnails:
        def thumbnail(figure: NewFigure): Either[Problems, NewFigure] =
          race.sources
            .converted(
              key,
              Body.Text("assets/fig-1-0.png assets/fig-1-0.png assets/fig-1-0.png assets/fig-2-0.png"),
              Source.Sha256("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"),
              creator
            )(using race.library)
            .map(_ => figure)
      val before = figures(world)
      val result =
        world.illustrations.choose(source, IllustrationService.Mode.Apply, illustrationRules, creator, thumbnails)
      assertEquals(result.left.toOption.map(_.toVector), Some(Vector(IllustrationService.Problem.Changed(source))))
      assertEquals(figures(world), before)
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Illustration)), None)
    }

  test("Calibre cover uploads preserve local rights, stable identity and original-byte fallback"):
    admitted() { world =>
      val service = world
      val bytes = Bytes.from(Vector[Byte](0x89.toByte, 'P', 'N', 'G', 1))
      val stored = loaded(
        service.upload(Asset.Source(" zqfig2001_tell "), Asset.Provider("calibre"), Asset.Key(" 42 "), bytes, creator)
      )
      assertEquals(
        stored.origin,
        Asset.Origin.Provider(
          Asset.Provider("calibre"),
          Asset.Key("42"),
          page = Some(Asset.Url("calibre:book/42")),
          original = None
        )
      )
      assertEquals(stored.figure.name, Name("cover-calibre-42.png"))
      assertEquals(stored.figure.bytes, bytes)
      assertEquals(stored.rights.statement, None)
      assertEquals(stored.rights.credit, Some(Attribution.Credit("Cover: the local Calibre library")))
      assertEquals(stored.geometry, None)
      assertEquals(stored.period, Asset.Period.open)
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), Some(stored))
      assertEquals(loaded(world.pictures.thumbnail(stored.uid)), stored.figure)
      val again = loaded(service.upload(source, Asset.Provider("calibre"), Asset.Key("42"), bytes, creator))
      assertEquals(again.uid, stored.uid)
      assert(again.revision.isAfter(stored.revision))
      assertEquals(loaded(world.displays.displayed(PictureTarget.Source(source), Some(MediaRole.Cover))).size, 1)
    }

  test("replacing a cover preserves illustrations and the previous picture's bytes"):
    admitted() { world =>
      val service = world
      val bytes = Bytes.from(Vector[Byte](0xff.toByte, 0xd8.toByte, 1))
      val old = loaded(service.upload(source, Asset.Provider("calibre"), Asset.Key("old"), bytes, creator))
      val _ = loaded(world.assets.addFigures(source, Vector(figure(Name("illustration.png"), 4)), creator))
      val illustration = loaded(world.assets.detail(source, Name("illustration.png")))
      val _ = loaded(world.displays.setSourcePicture(source, illustration.uid, MediaRole.Illustration, None, creator))
      val next = loaded(service.upload(source, Asset.Provider("calibre"), Asset.Key("next"), bytes, creator))
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)).map(_.uid), Some(next.uid))
      assertEquals(
        loaded(world.displays.sourcePicture(source, MediaRole.Illustration)).map(_.uid),
        Some(illustration.uid)
      )
      assertEquals(loaded(world.pictures.file(old.uid)).bytes, bytes)
      assertEquals(loaded(world.displays.links(old.uid)), Vector.empty)
    }

  test("a surrounding refusal rolls back the uploaded cover and source selection together"):
    admitted() { world =>
      val service = world
      val bytes = Bytes.from(Vector[Byte]('G', 'I', 'F', 1))
      val before = loaded(service.upload(source, Asset.Provider("calibre"), Asset.Key("before"), bytes, creator))
      val refused = NonEmptyVector.one(Asset.Problem.MissingSource(source))
      val result = world.transactions.atomically {
        service
          .upload(source, Asset.Provider("calibre"), Asset.Key("rolled-back"), bytes, creator)
          .flatMap(_ => Left(refused))
      }
      assertEquals(result, Left(refused))
      assertEquals(loaded(world.pictures.known(Asset.Provider("calibre"), Vector(Asset.Key("rolled-back")))), Map.empty)
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), Some(before))
    }

  test("invalid cover uploads publish no picture or selection"):
    admitted() { world =>
      val service = world
      val bytes = Bytes.from(Vector[Byte]('G', 'I', 'F'))
      assertEquals(
        service.upload(source, Asset.Provider("open-library"), Asset.Key("42"), bytes, creator),
        Left(NonEmptyVector.one(CoverService.Problem.Provider))
      )
      assertEquals(
        service.upload(source, Asset.Provider("calibre"), Asset.Key("  "), bytes, creator),
        Left(NonEmptyVector.one(CoverService.Problem.MissingKey))
      )
      assertEquals(
        service.upload(Asset.Source("missing"), Asset.Provider("calibre"), Asset.Key("42"), bytes, creator),
        Left(NonEmptyVector.one(Asset.Problem.MissingSource(Asset.Source("missing"))))
      )
      Vector(Bytes.from(Vector.empty), Bytes.from(Vector[Byte](1, 2, 3)), Bytes.from(Vector.fill[Byte](1025)(1)))
        .foreach { input =>
          assert(service.upload(source, Asset.Provider("calibre"), Asset.Key("42"), input, creator).isLeft)
        }
      assertEquals(loaded(world.pictures.known(Asset.Provider("calibre"), Vector(Asset.Key("42")))), Map.empty)
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), None)
    }

  test("licence fill previews and copies trimmed source rights only to blank source figures"):
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val _ = loaded(
        world.assets.addFigures(source, Vector(figure(Name("blank.png"), 1), figure(Name("explicit.png"), 2)), creator)
      )
      val explicit = loaded(world.assets.detail(source, Name("explicit.png")))
      val _ = loaded(world.assets.patch(source, explicit.figure.name, patch(explicit), creator))
      val external = loaded(
        world.pictures.save(
          provider(Asset.Provider("fixture"), Asset.Key("kept"), 3).modify(_.rights).setTo(Rights.empty),
          PictureTarget.Source(source),
          None,
          creator
        )
      ).asset
      val _ = loaded(world.sources.licensed(key, Source.Licence("  CC BY 4.0  ")))
      val before = figures(world)
      val sourceBefore = loaded(world.sources.get(key))
      val preview = loaded(world.figures.countLicences())
      assertEquals(
        preview,
        FigureService.Report(
          candidates = FigureService.Count(1),
          updated = FigureService.Count(0),
          mode = FigureService.Mode.Preview,
          bySource = Vector(FigureService.Tally(source, FigureService.Count(1)))
        )
      )
      assertEquals(loaded(world.figures.fillLicences(FigureService.Mode.Preview, creator)), preview)
      assertEquals(figures(world), before)
      val applied = loaded(world.figures.fillLicences(FigureService.Mode.Apply, creator))
      assertEquals(applied.candidates, FigureService.Count(1))
      assertEquals(applied.updated, FigureService.Count(1))
      val blank = loaded(world.assets.detail(source, Name("blank.png")))
      assertEquals(blank.rights.statement, Some(Licence.Statement("CC BY 4.0")))
      assert(blank.revision != before.head.revision)
      assertEquals(
        loaded(world.assets.detail(source, explicit.figure.name)).rights.statement,
        Some(Licence.Statement("CC0-1.0"))
      )
      assertEquals(loaded(world.assets.show(external.uid)), external)
      assertEquals(loaded(world.sources.get(key)), sourceBefore)
      assertEquals(loaded(world.figures.countLicences()).candidates, FigureService.Count(0))
      assertEquals(
        loaded(world.figures.fillLicences(FigureService.Mode.Apply, creator)).updated,
        FigureService.Count(0)
      )
    }

  test("licence fill leaves unlicensed figures alone and rolls back in the shared transaction"):
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val _ = loaded(world.assets.addFigures(source, Vector(figure(Name("figure.png"), 1)), creator))
      assertEquals(
        loaded(world.figures.fillLicences(FigureService.Mode.Apply, creator)).updated,
        FigureService.Count(0)
      )
      val before = figures(world)
      val refused = NonEmptyVector.one(Asset.Problem.MissingSource(source))
      val outcome = world.transactions.atomically {
        for
          _ <- world.sources.licensed(key, Source.Licence("CC0"))
          applied <- world.figures.fillLicences(FigureService.Mode.Apply, creator)
          _ = assertEquals(applied.updated, FigureService.Count(1))
          result <- Left(refused)
        yield result
      }
      assertEquals(outcome, Left(refused))
      assertEquals(figures(world), before)
      assertEquals(loaded(world.sources.get(key)).licence, None)
    }

  test("licence-fill tallies order counts descending and tied source keys by code point"):
    admitted() { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val keys = Vector(Citekey("zqfig2002_b"), Citekey("zqfig2002_a"), Citekey("zqfig2002_many"))
      keys.zipWithIndex.foreach { (key, index) =>
        val _ = loaded(world.sources.put(key, written, creator))
        val _ = loaded(world.sources.licensed(key, Source.Licence("CC0")))
        val files = if index == 2 then Vector(figure(Name("one.png"), 1), figure(Name("two.png"), 2))
        else Vector(figure(Name("one.png"), 1))
        val _ = loaded(world.assets.addFigures(Asset.Source.lift.carried(key), files, creator))
      }
      assertEquals(
        loaded(world.figures.countLicences()).bySource,
        Vector(
          FigureService.Tally(Asset.Source("zqfig2002_many"), FigureService.Count(2)),
          FigureService.Tally(Asset.Source("zqfig2002_a"), FigureService.Count(1)),
          FigureService.Tally(Asset.Source("zqfig2002_b"), FigureService.Count(1))
        )
      )
    }

  test("upload admission distinguishes an invalid source from an unknown source without changing state"):
    admitted() { world =>
      val invalid = Asset.Source("not a citekey")
      val absent = Asset.Source("missing2026_source")
      val before = loaded(world.sources.get(key))
      assertEquals(world.assets.admitted(source), Right(source))
      assertEquals(
        world.assets.admitted(invalid).left.map(_.toVector),
        Left(Vector(Asset.Problem.InvalidSource(invalid)))
      )
      assertEquals(
        world.assets.admitted(absent).left.map(_.toVector),
        Left(Vector(Asset.Problem.MissingSource(absent)))
      )
      assertEquals(loaded(world.sources.get(key)), before)
      assertEquals(figures(world), Vector.empty)
    }

  test("additive figures deduplicate names and hashes, preserve existing bytes and touch the source"):
    admitted() { world =>
      val before = loaded(world.sources.get(key))
      val first = figure(Name("a.png"), 1)
      val second = figure(Name("b.png"), 2)
      assertEquals(
        loaded(
          world.assets.addFigures(source, Vector(second, first, figure(Name("duplicate.png"), 1)), creator)
        ).accepted,
        AssetService.Count.Accepted(2)
      )
      val stored = figures(world)
      assertEquals(stored.map(_.figure), Vector(first, second))
      assertEquals(loaded(world.assets.show(stored.head.uid)).figure, first)
      assertEquals(loaded(world.assets.detail(source, first.name)).figure, first)
      val touched = loaded(world.sources.get(key)).updated
      val _ = loaded(world.assets.addFigures(source, Vector(figure(first.name, 3)), creator))
      assertEquals(figures(world).map(_.figure), Vector(first, second))
      assertEquals(figures(world).map(_.uid), stored.map(_.uid))
      assertEquals(figures(world).map(_.provenance.creator), Vector(creator, creator))
      assert(loaded(world.sources.get(key)).updated != before.updated)
      assert(loaded(world.sources.get(key)).updated != touched)
    }

  test("replacement retains identity across a hash rename and changes bytes under a retained name"):
    admitted() { world =>
      val a = figure(Name("a.png"), 1)
      val b = figure(Name("b.png"), 2)
      val _ = loaded(world.assets.addFigures(source, Vector(a, b, figure(Name("gone.png"), 3)), creator))
      val original = figures(world)
      val uidA = original.find(_.figure.name == a.name).getOrElse(fail("no a")).uid
      val uidB = original.find(_.figure.name == b.name).getOrElse(fail("no b")).uid
      val moved = figure(Name("c.png"), 2)
      val changed = figure(a.name, 4)
      val _ = loaded(world.assets.replaceFigures(source, Vector(moved, changed), creator))
      assertEquals(figures(world).map(_.figure), Vector(changed, moved))
      assertEquals(loaded(world.assets.detail(source, changed.name)).uid, uidA)
      assertEquals(loaded(world.assets.detail(source, moved.name)).uid, uidB)
      original.filter(_.figure.name != Name("gone.png")).foreach { previous =>
        val name = if previous.figure.name == a.name then changed.name else moved.name
        assert(world.assets.patch(source, name, patch(previous), creator).isLeft)
      }
      assert(world.assets.detail(source, Name("gone.png")).isLeft)
      val _ = loaded(world.assets.replaceFigures(source, Vector.empty, creator))
      assertEquals(figures(world), Vector.empty)
    }

  test("one-sided patches preserve bounds, reject inversions atomically and reject stale revisions"):
    admitted() { world =>
      val figureA = figure(Name("a.png"), 1)
      val _ = loaded(world.assets.addFigures(source, Vector(figureA), creator))
      val original = loaded(world.assets.detail(source, figureA.name))
      val start = loaded(world.assets.patch(source, figureA.name, patch(original, start = Some(Year(-1600L))), creator))
      assertEquals(start.period.start, Some(Year(-1600L)))
      assertEquals(start.period.end, None)
      val end = loaded(world.assets.patch(source, figureA.name, patch(start, end = Some(Year(-1200L))), creator))
      assertEquals(end.period.start, Some(Year(-1600L)))
      assertEquals(end.period.end, Some(Year(-1200L)))
      assert(world.assets.patch(source, figureA.name, patch(original), creator).isLeft)
      val inverted = Asset.Patch(
        revision = end.revision,
        kind = Some(Some(Asset.Kind.Map)),
        caption = Some(Some(Asset.Caption("Refused description"))),
        statement = Some(Some(Licence.Statement("CC-BY-4.0"))),
        geometry = Some(Some(geometry(lat = Place.Lat(2.0), lon = Place.Lon(1.0)))),
        start = None,
        end = Some(Some(Year(-1700L)))
      )
      val refused = world.assets.patch(source, figureA.name, inverted, creator)
      assert(refused.swap.toOption.exists(_.toVector.exists {
        case Asset.Problem.InvertedFigurePeriod(foundSource, name, start, end) =>
          foundSource == source && name == figureA.name && start == Year(-1600L) && end == Year(-1700L)
        case _ => false
      }))
      val unchanged = loaded(world.assets.detail(source, figureA.name))
      assertEquals(unchanged.period, end.period)
      assertEquals(unchanged.caption, end.caption)
      assertEquals(unchanged.kind, end.kind)
      assertEquals(unchanged.geometry, end.geometry)
      assertEquals(unchanged.rights.statement, end.rights.statement)
      assertEquals(unchanged.revision, end.revision)
      assertEquals(unchanged.figure, original.figure)
      assertEquals(unchanged.provenance.creator, original.provenance.creator)
    }

  test("metadata patches retain original bytes, thumbnails, identity and creation provenance"):
    admitted() { world =>
      val original = NewFigure(
        Name("large.png"),
        Mime("image/png"),
        Bytes.from(Vector.fill(1048576)(42.toByte)),
        Some(NewFigure.Width(1024)),
        Some(NewFigure.Height(1024))
      )
      val _ = loaded(world.assets.addFigures(source, Vector(original), creator))
      val added = loaded(world.assets.detail(source, original.name))
      val thumbnail = figure(Name("thumb.png"), 7)
      val _ = loaded(world.pictures.setThumbnail(added.uid, added.revision, thumbnail, creator))
      val before = loaded(world.assets.detail(source, original.name))
      val after = loaded(world.assets.patch(source, original.name, patch(before), creator))
      assertEquals(after.figure, before.figure)
      assertEquals(after.thumbnail, before.thumbnail)
      assertEquals(after.uid, before.uid)
      assertEquals(after.origin, before.origin)
      assertEquals(after.provenance.creator, before.provenance.creator)
      assertEquals(after.provenance.created, before.provenance.created)
      assertEquals(after.provenance.origin, before.provenance.origin)
      assertEquals(after.caption, Some(Asset.Caption("A plan")))
      assert(after.revision != before.revision)
      assert(summon[Ordering[Asset.Time]].lt(before.provenance.updated, after.provenance.updated))
      assertEquals(loaded(world.assets.detail(source, original.name)), after)
    }

  test("figure ordering uses code points under a linguistic database collation"):
    admitted() { world =>
      val ordered =
        Vector(Name("!.png"), Name("A.png"), Name("a.png"), Name("á.png"), Name("\ue000.png"), Name("𐎀.png"))
      val incoming = ordered.zipWithIndex.map((name, index) => figure(name, index))
      val _ = loaded(world.assets.addFigures(source, incoming.reverse, creator))
      assertEquals(figures(world).map(_.figure.name), ordered)
      assertEquals(figures(world).map(_.uid), figures(world).map(_.uid))
    }

  test("a source-touch refusal rolls back every inserted figure and the source's timestamp"):
    admitted(refusing = true) { world =>
      val before = loaded(world.sources.get(key))
      assert(
        world.assets.addFigures(source, Vector(figure(Name("a.png"), 1), figure(Name("b.png"), 2)), creator).isLeft
      )
      assertEquals(figures(world), Vector.empty)
      assertEquals(loaded(world.sources.get(key)).updated, before.updated)
    }

  test("missing sources and figures are refused; an empty additive upload remains empty"):
    admitted() { world =>
      assert(
        world.assets.addFigures(Asset.Source("zqmissing2000_source"), Vector(figure(Name("a.png"), 1)), creator).isLeft
      )
      assert(world.assets.detail(source, Name("absent.png")).isLeft)
      assertEquals(
        loaded(world.assets.addFigures(source, Vector.empty, creator)).accepted,
        AssetService.Count.Accepted(0)
      )
      assertEquals(figures(world), Vector.empty)
    }

  test(
    "provider refresh preserves identity, creator, kind and first location while replacing binary and rights fields"
  ):
    admitted() { world =>
      val first = provider(Asset.Provider("zq-provider"), Asset.Key("zq-picture"), 1)
      assertEquals(loaded(world.pictures.known(first.provider, Vector(first.key))), Map.empty)
      val inserted = loaded(world.pictures.save(first, place, None, creator))
      assertEquals(inserted.change, Asset.Saved.Change.Inserted)
      assertEquals(inserted.asset.geometry, locations(place).geometry)
      assertEquals(inserted.asset.period, locations(place).period)
      val next = provider(first.provider, first.key, 2)
      val updated = loaded(world.pictures.save(next, event, Some(inserted.asset.revision), Creator.Unknown(None)))
      assertEquals(updated.change, Asset.Saved.Change.Updated)
      assertEquals(updated.asset.uid, inserted.asset.uid)
      assertEquals(updated.asset.provenance.creator, creator)
      assertEquals(updated.asset.provenance.created, inserted.asset.provenance.created)
      assertEquals(updated.asset.kind, inserted.asset.kind)
      assertEquals(updated.asset.geometry, inserted.asset.geometry)
      assertEquals(updated.asset.period, inserted.asset.period)
      assertEquals(updated.asset.figure, next.figure)
      assertEquals(updated.asset.rights, next.rights)
      assertEquals(
        updated.asset.origin,
        Asset.Origin.Provider(next.provider, next.key, page = Some(next.page), original = next.original)
      )
      assertEquals(loaded(world.pictures.file(updated.asset.uid)), next.figure)
      assertEquals(
        loaded(world.pictures.known(first.provider, Vector(first.key))).get(first.key),
        Some(Asset.Known(updated.asset.uid, updated.asset.revision, next.rights))
      )
      assert(world.pictures.save(first, place, Some(inserted.asset.revision), creator).isLeft)
    }

  test("thumbnail setters and revoked-rights refresh retain original bytes and reject stale edits"):
    admitted() { world =>
      val first = provider(Asset.Provider("zq-provider"), Asset.Key("zq-picture"), 1)
      val inserted = loaded(world.pictures.save(first, place, None, creator)).asset
      assert(world.pictures.thumbnail(inserted.uid).isLeft)
      val thumbnail = figure(first.figure.name, 9)
      val pictured = loaded(world.pictures.setThumbnail(inserted.uid, inserted.revision, thumbnail, creator))
      assertEquals(loaded(world.pictures.thumbnail(inserted.uid)), thumbnail)
      val revoked =
        Rights(statement = Some(Licence.Statement("All rights reserved")), url = None, author = None, credit = None)
      val refreshed = loaded(world.pictures.refreshRights(inserted.uid, pictured.revision, revoked, creator))
      assertEquals(refreshed.figure, first.figure)
      assertEquals(refreshed.thumbnail, Some(thumbnail))
      assertEquals(refreshed.rights, revoked)
      assertEquals(refreshed.provenance.creator, inserted.provenance.creator)
      assert(world.pictures.setThumbnail(inserted.uid, inserted.revision, figure(first.figure.name, 8), creator).isLeft)
      assertEquals(loaded(world.pictures.thumbnail(inserted.uid)), thumbnail)
    }

  test("a source's figure and local covers fall back to their own bytes; missing targets publish no provider row"):
    admitted() { world =>
      val sourceFigure = figure(Name("source.png"), 5)
      val _ = loaded(world.assets.addFigures(source, Vector(sourceFigure), creator))
      assertEquals(loaded(world.pictures.thumbnail(figures(world).head.uid)), sourceFigure)
      Vector(Asset.Provider("calibre"), Asset.Provider("open-library")).foreach { owner =>
        val cover = provider(owner, Asset.Key("zq-cover"), 3)
        val saved = loaded(world.pictures.save(cover, PictureTarget.Source(source), None, creator)).asset
        assertEquals(saved.period, Asset.Period.open)
        assertEquals(saved.geometry, None)
        assertEquals(loaded(world.pictures.thumbnail(saved.uid)), cover.figure)
      }
      val refused = provider(Asset.Provider("zq-provider"), Asset.Key("zq-missing"), 4)
      assert(world.pictures.save(refused, PictureTarget.Event(PictureTarget.Id("zq_absent")), None, creator).isLeft)
      assertEquals(loaded(world.pictures.known(refused.provider, Vector(refused.key))), Map.empty)
    }

  test("competing rights refreshes from one revision commit exactly one edit"):
    admitted() { world =>
      val first = provider(Asset.Provider("zq-provider"), Asset.Key("zq-race"), 1)
      val saved = loaded(world.pictures.save(first, place, None, creator)).asset
      val a = Rights(Some(Licence.Statement("CC0-1.0")), None, None, Some(Attribution.Credit("First edit")))
      val b = Rights(Some(Licence.Statement("CC-BY-4.0")), None, None, Some(Attribution.Credit("Second edit")))
      val race = Race(world.pictures, summon[Granted.MediaWrite])
      val by = creator
      val results = Scope.supervisedWith(race) {
        val one = Scope.fork(race.pictures.refreshRights(saved.uid, saved.revision, a, by)(using race.authority))
        val two = Scope.fork(race.pictures.refreshRights(saved.uid, saved.revision, b, by)(using race.authority))
        Vector(one.join(), two.join())
      }
      assertEquals(results.count(_.isRight), 1)
      assertEquals(results.count(_.isLeft), 1)
      val stored = loaded(world.assets.show(saved.uid))
      assertEquals(results.flatMap(_.toOption).map(_.rights), Vector(stored.rights))
      assertEquals(stored.figure, first.figure)
    }

  test("display links upsert their metadata and retain a matching basis when none replaces it"):
    admitted() { world =>
      val _ = loaded(world.assets.addFigures(source, Vector(figure(Name("a.png"), 1)), creator))
      val stored = figures(world).head
      val link = DisplayedPicture(
        stored.uid,
        place,
        MediaRole.Image,
        Some(DisplayedPicture.Property("P18")),
        Some(DisplayedPicture.Item("Q1")),
        DisplayedPicture.Rank(1),
        Some(DisplayedPicture.Basis("own"))
      )
      assertEquals(loaded(world.displays.display(link, creator)), DisplayedPicture.Change.Inserted)
      val next = link
        .modify(_.property)
        .setTo(None)
        .modify(_.item)
        .setTo(Some(DisplayedPicture.Item("Q2")))
        .modify(_.rank)
        .setTo(DisplayedPicture.Rank(2))
        .modify(_.basis)
        .setTo(None)
      assertEquals(loaded(world.displays.display(next, creator)), DisplayedPicture.Change.Updated)
      val expected = next.modify(_.basis).setTo(link.basis)
      assertEquals(loaded(world.displays.links(stored.uid)), Vector(expected))
      assertEquals(loaded(world.displays.displayed(place, Some(MediaRole.Image))), Vector(expected))
      val refused = next.modify(_.target).setTo(PictureTarget.Event(PictureTarget.Id("zq_absent")))
      assert(world.displays.display(refused, creator).isLeft)
      assertEquals(loaded(world.displays.links(stored.uid)), Vector(expected))
    }

  test("source selection replaces only its role and preserves an existing link's rank, item and basis"):
    admitted() { world =>
      val _ =
        loaded(world.assets.addFigures(source, Vector(figure(Name("a.png"), 1), figure(Name("b.png"), 2)), creator))
      val a = figures(world).head
      val b = figures(world).last
      val existing = DisplayedPicture(
        a.uid,
        PictureTarget.Source(source),
        MediaRole.Cover,
        Some(DisplayedPicture.Property("P18")),
        Some(DisplayedPicture.Item("Q1")),
        DisplayedPicture.Rank(7),
        Some(DisplayedPicture.Basis("own"))
      )
      val _ = loaded(world.displays.display(existing, creator))
      val selected = loaded(
        world.displays
          .setSourcePicture(source, a.uid, MediaRole.Cover, Some(DisplayedPicture.Property("P279")), creator)
      )
      assertEquals(selected.rank, existing.rank)
      assertEquals(selected.item, existing.item)
      assertEquals(selected.basis, existing.basis)
      val retained = existing.modify(_.target).setTo(place)
      val _ = loaded(world.displays.display(retained, creator))
      val _ = loaded(world.displays.setSourcePicture(source, b.uid, MediaRole.Cover, None, creator))
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)).map(_.uid), Some(b.uid))
      assertEquals(loaded(world.displays.links(a.uid)), Vector(retained))
      assertEquals(
        loaded(world.displays.displayed(PictureTarget.Source(source), Some(MediaRole.Cover))).map(_.asset),
        Vector(b.uid)
      )
    }

  test("conversion preserves displayed links to a renamed figure and cascades deleted figures"):
    admitted() { world =>
      val _ =
        loaded(world.assets.addFigures(source, Vector(figure(Name("a.png"), 1), figure(Name("b.png"), 2)), creator))
      val a = figures(world).head
      val b = figures(world).last
      val _ = loaded(
        world.displays
          .display(DisplayedPicture(a.uid, place, MediaRole.Image, None, None, DisplayedPicture.Rank(0), None), creator)
      )
      val _ = loaded(world.displays.setSourcePicture(source, b.uid, MediaRole.Illustration, None, creator))
      val moved = figure(Name("c.png"), 2)
      val _ = loaded(world.assets.replaceFigures(source, Vector(moved), creator))
      val selected =
        loaded(world.displays.sourcePicture(source, MediaRole.Illustration)).getOrElse(fail("no illustration"))
      assertEquals(selected.uid, b.uid)
      assertEquals(selected.figure, moved)
      assertEquals(loaded(world.displays.displayed(place, None)), Vector.empty)
      assert(world.displays.links(a.uid).isLeft)
      assert(world.displays.setSourcePicture(source, a.uid, MediaRole.Cover, None, creator).isLeft)
    }

  test("nested display lists keep code-point target order under the database's ICU collation"):
    admitted() { world =>
      val _ = loaded(world.assets.addFigures(source, Vector(figure(Name("a.png"), 1)), creator))
      val stored = figures(world).head
      orderedTargets.reverse.foreach { target =>
        val _ = loaded(
          world.displays.display(
            DisplayedPicture(stored.uid, target, MediaRole.Image, None, None, DisplayedPicture.Rank(0), None),
            creator
          )
        )
      }
      assertEquals(loaded(world.displays.links(stored.uid)).map(_.target), orderedTargets)
      assertEquals(loaded(world.displays.links(stored.uid)).map(_.target), orderedTargets)
    }

  test("concurrent source picture selections publish exactly one selected asset"):
    admitted() { world =>
      val _ =
        loaded(world.assets.addFigures(source, Vector(figure(Name("a.png"), 1), figure(Name("b.png"), 2)), creator))
      val a = figures(world).head
      val b = figures(world).last
      val race = SelectionRace(world.displays, summon[Granted.MediaWrite])
      val key = source
      val by = creator
      val results = Scope.supervisedWith(race) {
        val one =
          Scope.fork(race.displays.setSourcePicture(key, a.uid, MediaRole.Cover, None, by)(using race.authority))
        val two =
          Scope.fork(race.displays.setSourcePicture(key, b.uid, MediaRole.Cover, None, by)(using race.authority))
        Vector(one.join(), two.join())
      }
      assert(results.forall(_.isRight))
      val selected = loaded(world.displays.displayed(PictureTarget.Source(source), Some(MediaRole.Cover)))
      assertEquals(selected.size, 1)
      assert(Set(a.uid, b.uid).contains(selected.head.asset))
    }

  test("media reads retain totals past the final page and use a unique order for tied provider rows"):
    admitted() { world =>
      val _ = loaded(world.assets.addFigures(source, Vector(figure(Name("source.png"), 17)), creator))
      val sourceFigure = figures(world).head
      val owned = Vector(Asset.Key("a"), Asset.Key("b"), Asset.Key("c")).map { key =>
        loaded(
          world.pictures.save(provider(Asset.Provider("commons"), key, 1), PictureTarget.Source(source), None, creator)
        ).asset
      }
      val expected = owned.sortWith((left, right) => left.uid.precedes(right.uid)).map(_.uid) :+ sourceFigure.uid
      val first = loaded(world.reads.list(MediaItem.Query.all, Paging.first(Paging.Size(2))))
      val second = loaded(world.reads.list(MediaItem.Query.all, Paging(Paging.Size(2), Paging.Offset(2))))
      val after = loaded(world.reads.list(MediaItem.Query.all, Paging(Paging.Size(2), Paging.Offset(90))))
      assertEquals(first.items.map(_.uid) ++ second.items.map(_.uid), expected)
      assertEquals(Vector(first.total, second.total, after.total), Vector.fill(3)(Paging.Total(4)))
      assertEquals(after.items, Vector.empty)
      val shown = loaded(world.reads.show(owned.head.uid))
      assertEquals(shown.name, owned.head.figure.name)
      assertEquals(shown.size, Bytes.Size(2L))
      assertEquals(shown.origin, owned.head.origin)
      assertEquals(shown.thumbnail, MediaItem.Thumbnail.Absent)
      assertEquals(loaded(world.reads.show(sourceFigure.uid)).origin, sourceFigure.origin)
      val _ = loaded(world.assets.replaceFigures(source, Vector.empty, creator))
      assert(world.reads.show(sourceFigure.uid).isLeft)
    }

  test("media filters use provider, exact licence, displayed target and SQL text wildcard semantics"):
    admitted() { world =>
      val _ = loaded(world.assets.addFigures(source, Vector(figure(Name("a%c.png"), 17)), creator))
      val first = loaded(
        world.pictures.save(provider(Asset.Provider("commons"), Asset.Key("item-a"), 1), place, None, creator)
      ).asset
      val second = loaded(
        world.pictures.save(provider(Asset.Provider("museum"), Asset.Key("item-b"), 2), event, None, creator)
      ).asset
      val _ = loaded(
        world.displays.display(
          DisplayedPicture(first.uid, place, MediaRole.Image, None, None, DisplayedPicture.Rank(1), None),
          creator
        )
      )
      val _ = loaded(
        world.displays.display(
          DisplayedPicture(second.uid, event, MediaRole.Image, None, None, DisplayedPicture.Rank(1), None),
          creator
        )
      )
      val paging = Paging.first(Paging.Size(20))
      def found(query: MediaItem.Query): Vector[MediaItem] = loaded(world.reads.list(query, paging)).items
      assertEquals(found(MediaItem.Query.all.modify(_.provider).setTo(Some(MediaItem.Facet.Key("source")))).size, 1)
      assertEquals(
        found(MediaItem.Query.all.modify(_.provider).setTo(Some(MediaItem.Facet.Key("commons")))).map(_.uid),
        Vector(first.uid)
      )
      assertEquals(found(MediaItem.Query.all.modify(_.licence).setTo(Some(MediaItem.Facet.Key("none")))).size, 1)
      assertEquals(
        found(MediaItem.Query.all.modify(_.licence).setTo(Some(MediaItem.Facet.Key("CC-BY-4.0")))).map(_.uid),
        Vector(second.uid)
      )
      assertEquals(
        found(MediaItem.Query.all.modify(_.place).setTo(Some(PictureTarget.Id("zq_place")))).map(_.uid),
        Vector(first.uid)
      )
      assertEquals(
        found(MediaItem.Query.all.modify(_.event).setTo(Some(PictureTarget.Id("zq_event")))).map(_.uid),
        Vector(second.uid)
      )
      assertEquals(
        found(MediaItem.Query.all.modify(_.text).setTo(Some(MediaItem.Text(" Synthetic CREDIT ")))).map(_.uid),
        Vector(second.uid)
      )
      assertEquals(
        found(MediaItem.Query.all.modify(_.text).setTo(Some(MediaItem.Text("item-a")))).map(_.uid),
        Vector(first.uid)
      )
      assertEquals(found(MediaItem.Query.all.modify(_.text).setTo(Some(MediaItem.Text("a\\%c")))).size, 1)
      assertEquals(found(MediaItem.Query.all.modify(_.text).setTo(Some(MediaItem.Text("%")))).size, 3)
      assertEquals(found(MediaItem.Query.all.modify(_.text).setTo(Some(MediaItem.Text("  ")))).size, 3)
      assertEquals(found(MediaItem.Query.all.modify(_.text).setTo(Some(MediaItem.Text("absent")))), Vector.empty)
      assertEquals(loaded(world.reads.show(first.uid)).targets, loaded(world.displays.links(first.uid)))
      val facets = loaded(world.reads.facets)
      assertEquals(
        facets.providers.map(_.key),
        Vector(MediaItem.Facet.Key("commons"), MediaItem.Facet.Key("museum"), MediaItem.Facet.Key("source"))
      )
      assertEquals(
        facets.licences.map(_.key),
        Vector(MediaItem.Facet.Key("CC-BY-4.0"), MediaItem.Facet.Key("CC0-1.0"), MediaItem.Facet.Key("none"))
      )
      assert(facets.providers.forall(_.count == Paging.Total(1)))
      def titled(title: MediaItem.Title): Vector[Id[Asset]] =
        found(MediaItem.Query.all.modify(_.title).setTo(Some(title))).map(_.uid)
      assertEquals(titled(MediaItem.Title("PROVIDER-NEXT")), Vector(second.uid))
      assertEquals(titled(MediaItem.Title("provider")).toSet, Set(first.uid, second.uid))
      assertEquals(titled(MediaItem.Title("Synthetic")), Vector.empty)
      assertEquals(titled(MediaItem.Title("  ")).size, 3)
      val drawn = loaded(world.assets.detail(source, Name("a%c.png")))
      val _ = loaded(world.assets.patch(source, drawn.figure.name, patch(drawn), creator))
      assertEquals(titled(MediaItem.Title("a plan")), Vector(drawn.uid))
      assertEquals(titled(MediaItem.Title("a\\%c")), Vector.empty)
    }

  test("geo reads keep point-on-surface metadata, null dates and exclusive window ends"):
    admitted() { world =>
      val dated = loaded(
        world.pictures.save(provider(Asset.Provider("commons"), Asset.Key("dated"), 1), place, None, creator)
      ).asset
      val undated = loaded(
        world.pictures.save(provider(Asset.Provider("commons"), Asset.Key("undated"), 1), event, None, creator)
      ).asset
      val noPoint = loaded(
        world.pictures.save(
          provider(Asset.Provider("museum"), Asset.Key("no-point"), 1),
          PictureTarget.Source(source),
          None,
          creator
        )
      ).asset
      val all = loaded(world.reads.geo(MediaItem.GeoQuery.all, Paging.Size(20)))
      assertEquals(all.map(_.picture.uid), Vector(dated.uid, undated.uid))
      assertEquals(all.head.point, Place.Point(lat = Place.Lat(40.0), lon = Place.Lon(34.5)))
      assertEquals(all.head.period, dated.period)
      assert(!all.exists(_.picture.uid == noPoint.uid))
      val in = MediaItem.GeoQuery.all.modify(_.from).setTo(Some(Year(-1600L))).modify(_.to).setTo(Some(Year(-1200L)))
      assertEquals(loaded(world.reads.geo(in, Paging.Size(20))).map(_.picture.uid), Vector(dated.uid))
      assertEquals(loaded(world.reads.geo(in.modify(_.to).setTo(Some(Year(-1600L))), Paging.Size(20))), Vector.empty)
      assertEquals(
        loaded(world.reads.geo(in.modify(_.from).setTo(Some(Year(-1199L))).modify(_.to).setTo(None), Paging.Size(20))),
        Vector.empty
      )
      assertEquals(
        loaded(world.reads.geo(MediaItem.GeoQuery.all.modify(_.to).setTo(Some(Year(-2000L))), Paging.Size(20))).size,
        2
      )
      assert(world.reads.geo(in.modify(_.from).setTo(Some(Year(-1100L))), Paging.Size(20)).isLeft)
      assertEquals(
        loaded(world.reads.geo(MediaItem.GeoQuery.all.modify(_.kind).setTo(Some(Asset.Kind.Map)), Paging.Size(20))),
        Vector.empty
      )
    }

  test("read pages and facet ties use code-point order for punctuation, accents and supplementary text"):
    admitted() { world =>
      val names = Vector(Name("!.png"), Name("A.png"), Name("a.png"), Name("á.png"), Name("\ue000.png"), Name("𐎀.png"))
      val _ = loaded(
        world.assets.addFigures(source, names.zipWithIndex.map((name, index) => figure(name, index + 1)), creator)
      )
      val all = loaded(world.reads.list(MediaItem.Query.all, Paging.first(Paging.Size(20))))
      assertEquals(all.items.map(_.name), names)
      val first = loaded(world.reads.list(MediaItem.Query.all, Paging.first(Paging.Size(3))))
      val second = loaded(world.reads.list(MediaItem.Query.all, Paging(Paging.Size(3), Paging.Offset(3))))
      assertEquals(first.items ++ second.items, all.items)
      val providers = Vector(
        Asset.Provider("A"),
        Asset.Provider("a"),
        Asset.Provider("á"),
        Asset.Provider("\ue000"),
        Asset.Provider("𐎀")
      )
      providers.foreach(owner =>
        val _ = loaded(
          world.pictures.save(provider(owner, Asset.Key("unicode"), 1), PictureTarget.Source(source), None, creator)
        )
      )
      assertEquals(
        loaded(world.reads.facets).providers.map(_.key),
        Vector(MediaItem.Facet.Key("source")) ++ providers.map(MediaItem.Facet.Key.lift.carried(_))
      )
    }

  test("text filters retain the restored collation's lowercase, wildcard and escape behavior"):
    admitted() { world =>
      val names = Vector(Name("á.png"), Name("a𐎀c.png"), Name("İ.png"), Name("ı.png"), Name("ς.png"), Name("ß.png"))
      val _ = loaded(
        world.assets.addFigures(source, names.zipWithIndex.map((name, index) => figure(name, index + 1)), creator)
      )
      val cases = Vector(
        MediaItem.Text("Á") -> (if folding == Like.Folding.Unicode then Vector(Name("á.png")) else Vector.empty),
        MediaItem.Text("a_c") -> Vector(Name("a𐎀c.png")),
        MediaItem.Text("i") -> (if folding == Like.Folding.Unicode then Vector(Name("İ.png")) else Vector.empty),
        MediaItem.Text("İ") -> Vector(Name("İ.png")),
        MediaItem.Text("σ") -> Vector.empty,
        MediaItem.Text("ẞ") -> (if folding == Like.Folding.Unicode then Vector(Name("ß.png")) else Vector.empty)
      )
      cases.foreach { (query, expected) =>
        assertEquals(
          loaded(
            world.reads.list(MediaItem.Query.all.modify(_.text).setTo(Some(query)), Paging.first(Paging.Size(20)))
          ).items.map(_.name),
          expected
        )
      }
    }

  test("licence filtering distinguishes blank statements from padded labels while facets trim spaces"):
    admitted() { world =>
      val cases = Vector(
        Asset.Key("missing") -> None,
        Asset.Key("empty") -> Some(Licence.Statement("")),
        Asset.Key("spaces") -> Some(Licence.Statement("   ")),
        Asset.Key("literal") -> Some(Licence.Statement("none")),
        Asset.Key("padded") -> Some(Licence.Statement(" none ")),
        Asset.Key("tab") -> Some(Licence.Statement("\t")),
        Asset.Key("plain-cc0") -> Some(Licence.Statement("CC0-1.0")),
        Asset.Key("padded-cc0") -> Some(Licence.Statement(" CC0-1.0 "))
      )
      val stored = cases.map { (key, statement) =>
        val input = provider(Asset.Provider("commons"), key, 1).modify(_.rights.statement).setTo(statement)
        key -> loaded(world.pictures.save(input, PictureTarget.Source(source), None, creator)).asset.uid
      }.toMap
      val none = MediaItem.Query.all.modify(_.licence).setTo(Some(MediaItem.Facet.Key("none")))
      val selected = loaded(world.reads.list(none, Paging.first(Paging.Size(20))))
      assertEquals(
        selected.items.map(_.uid).toSet,
        Vector(Asset.Key("missing"), Asset.Key("empty"), Asset.Key("spaces"), Asset.Key("literal"))
          .flatMap(stored.get)
          .toSet
      )
      assertEquals(selected.total, Paging.Total(4))
      val cc0 = MediaItem.Query.all.modify(_.licence).setTo(Some(MediaItem.Facet.Key("CC0-1.0")))
      assertEquals(
        loaded(world.reads.list(cc0, Paging.first(Paging.Size(20)))).items.map(_.uid),
        stored.get(Asset.Key("plain-cc0")).toVector
      )
      val facets = loaded(world.reads.facets).licences
      assertEquals(
        facets,
        Vector(
          MediaItem.Facet(MediaItem.Facet.Key("none"), Paging.Total(5)),
          MediaItem.Facet(MediaItem.Facet.Key("CC0-1.0"), Paging.Total(2)),
          MediaItem.Facet(MediaItem.Facet.Key("\t"), Paging.Total(1))
        )
      )
    }

  test("patches distinguish omitted fields from explicit clearing and retain identity, bytes and source time"):
    admitted() { world =>
      val input = figure(Name("clear.png"), 9)
      val _ = loaded(world.assets.addFigures(source, Vector(input), creator))
      val original = loaded(world.assets.detail(source, input.name))
      val touched = loaded(world.sources.get(key)).updated
      val populated = loaded(
        world.assets.patch(
          source,
          input.name,
          patch(original, start = Some(Year(-1600L)), end = Some(Year(-1200L)))
            .modify(_.geometry)
            .setTo(Some(Some(geometry(lat = Place.Lat(40.0), lon = Place.Lon(34.5))))),
          creator
        )
      )
      val keep = Asset.Patch(
        revision = populated.revision,
        kind = None,
        caption = None,
        statement = None,
        geometry = None,
        start = None,
        end = None
      )
      val kept = loaded(world.assets.patch(source, input.name, keep, creator))
      assertEquals(kept.kind, populated.kind)
      assertEquals(kept.caption, populated.caption)
      assertEquals(kept.rights, populated.rights)
      assertEquals(kept.period, populated.period)
      assertEquals(kept.geometry, populated.geometry)
      val partial = loaded(
        world.assets.patch(
          source,
          input.name,
          keep.modify(_.revision).setTo(kept.revision).modify(_.start).setTo(Some(None)),
          creator
        )
      )
      assertEquals(partial.period.start, None)
      assertEquals(partial.period.end, Some(Year(-1200L)))
      val clear = Asset.Patch(
        revision = partial.revision,
        kind = Some(None),
        caption = Some(None),
        statement = Some(None),
        geometry = Some(None),
        start = Some(None),
        end = Some(None)
      )
      val cleared = loaded(world.assets.patch(source, input.name, clear, creator))
      assertEquals(cleared.kind, None)
      assertEquals(cleared.caption, None)
      assertEquals(cleared.rights.statement, None)
      assertEquals(cleared.geometry, None)
      assertEquals(cleared.period, Asset.Period.open)
      assertEquals(cleared.uid, original.uid)
      assertEquals(cleared.figure, original.figure)
      assertEquals(cleared.provenance.creator, original.provenance.creator)
      assertEquals(cleared.provenance.created, original.provenance.created)
      assertEquals(loaded(world.sources.get(key)).updated, touched)
      assert(world.assets.patch(source, input.name, clear, creator).isLeft)
      assertEquals(loaded(world.assets.detail(source, input.name)), cleared)
    }

  test("source metadata reads retain hashes, dates and provenance and return an empty missing-source list"):
    admitted() { world =>
      assertEquals(loaded(world.reads.figures(Asset.Source("zqnone1900_x"))), Vector.empty)
      assert(world.reads.detail(Asset.Source("zqnone1900_x"), Name("missing.png")).isLeft)
      val a = figure(Name("a.png"), 1)
      val b = figure(Name("b.png"), 2)
      val _ = loaded(world.assets.addFigures(source, Vector(b, a), creator))
      val original = loaded(world.assets.detail(source, a.name))
      val updated = loaded(
        world.assets.patch(
          source,
          a.name,
          patch(original, start = Some(Year(-1600L)), end = Some(Year(-1200L)))
            .modify(_.geometry)
            .setTo(Some(Some(geometry(lat = Place.Lat(40.0), lon = Place.Lon(34.5))))),
          creator
        )
      )
      val all = loaded(world.reads.figures(source))
      assertEquals(all.map(_.name), Vector(a.name, b.name))
      val detail = loaded(world.reads.detail(source, a.name))
      assertEquals(all.head, detail)
      assertEquals(detail.uid, updated.uid)
      assertEquals(detail.revision, updated.revision)
      assertEquals(detail.mime, updated.figure.mime)
      assertEquals(detail.size, Bytes.size(updated.figure.bytes))
      assertEquals(detail.sha256, updated.figure.sha256)
      assertEquals(detail.width, updated.figure.width)
      assertEquals(detail.height, updated.figure.height)
      assertEquals(detail.kind, updated.kind)
      assertEquals(detail.caption, updated.caption)
      assertEquals(detail.statement, updated.rights.statement)
      assertEquals(detail.period, updated.period)
      assertEquals(detail.point, updated.geometry.flatMap(_.position))
      assertEquals(detail.creator, updated.provenance.creator)
      assertEquals(detail.created, updated.provenance.created)
      assert(world.reads.detail(source, Name("missing.png")).isLeft)
    }

object AssetServiceContract:
  final class RemoteCover(result: Either[Problems, OpenLibrary.Download]) extends OpenLibrary.Fetch:
    private val requested: AtomicReference[Vector[CoverChoice.Key]] = AtomicReference(Vector.empty[CoverChoice.Key])
    def keys: Vector[CoverChoice.Key] = requested.get()
    def picture(key: CoverChoice.Key): Either[Problems, OpenLibrary.Download] =
      val _ = requested.updateAndGet(_ :+ key)
      result

  def remoteKey: CoverChoice.Key = CoverChoice.Key.Isbn(CoverChoice.Isbn("9781234567890"))
  def remotePicture: ProviderAsset = ProviderAsset(
    Asset.Provider("open-library"),
    OpenLibrary.Key.stored(remoteKey),
    figure(OpenLibrary.Key.name(remoteKey), 1),
    Some(figure(OpenLibrary.Key.name(remoteKey), 2)),
    Rights(None, None, None, Some(Attribution.Credit("Cover: Open Library"))),
    Asset.Url("https://openlibrary.example.test/isbn/9781234567890"),
    Some(Asset.Url("https://covers.example.test/b/isbn/9781234567890-L.jpg")),
    Some(Asset.Kind.Photo)
  )
  def collectionItem(
      isbn: Option[SourceCollection.Value],
      oclc: Option[SourceCollection.Value]
  ): SourceCollection.Item =
    SourceCollection.Item(
      SourceCollection.Id("42"),
      SourceCollection.Metadata(
        title = None,
        authors = Vector.empty,
        published = None,
        publisher = None,
        description = None,
        tags = Vector.empty,
        identifiers = (isbn
          .map(SourceCollection.Name("isbn") -> _)
          .toVector ++ oclc.map(SourceCollection.Name("oclc") -> _).toVector).toMap
      ),
      Vector.empty,
      SourceCollection.HasCover(literal = false)
    )

  final class LocalCollection(
      result: Either[Plugin.Failure, Option[SourceFetcher.File]],
      metadata: Either[Plugin.Failure, Option[SourceCollection.Item]] = Right(None),
      entries: Map[SourceCollection.Id, (Option[SourceFetcher.File], Option[SourceCollection.Item])] = Map.empty
  ) extends SourceCollection:
    private val requested: AtomicReference[Vector[SourceCollection.Id]] =
      AtomicReference(Vector.empty[SourceCollection.Id])
    private val described: AtomicReference[Vector[SourceCollection.Id]] =
      AtomicReference(Vector.empty[SourceCollection.Id])
    def ids: Vector[SourceCollection.Id] = requested.get()
    def metadataIds: Vector[SourceCollection.Id] = described.get()
    def options: SourceCollection.Options = SourceCollection.Options(
      SourceCollection.Title("Calibre fixture"),
      SourceCollection.Description("Fixture covers"),
      Set(SourceCollection.Capability.Read)
    )
    def reach: Either[Plugin.Failure, Unit] = Right(())
    def cover(id: SourceCollection.Id): Either[Plugin.Failure, Option[SourceFetcher.File]] =
      val _ = requested.updateAndGet(_ :+ id)
      if entries.nonEmpty then Right(entries.get(id).flatMap(_._1)) else result
    def search(query: SourceCollection.Query): Either[Plugin.Failure, Vector[SourceCollection.Item]] =
      Assertions.fail("cover lookup searched the collection")
    def item(id: SourceCollection.Id): Either[Plugin.Failure, Option[SourceCollection.Item]] =
      val _ = described.updateAndGet(_ :+ id)
      if entries.nonEmpty then Right(entries.get(id).flatMap(_._2)) else metadata
    def original(
        id: SourceCollection.Id,
        format: Option[SourceFetcher.File.Extension]
    ): Either[Plugin.Failure, SourceFetcher.File] =
      Assertions.fail("cover lookup read an original")
    def add(
        metadata: SourceCollection.Metadata,
        file: SourceFetcher.File
    ): Either[Plugin.Failure, SourceCollection.Id] =
      Assertions.fail("cover lookup wrote to the collection")
    def replace(id: SourceCollection.Id, file: SourceFetcher.File): Either[Plugin.Failure, Unit] =
      Assertions.fail("cover lookup wrote to the collection")
    def update(
        id: SourceCollection.Id,
        metadata: SourceCollection.Metadata
    ): Either[Plugin.Failure, Vector[SourceCollection.Change]] =
      Assertions.fail("cover lookup wrote to the collection")
    def set(id: SourceCollection.Id, fields: Vector[SourceCollection.Field]): Either[Plugin.Failure, Unit] =
      Assertions.fail("cover lookup wrote to the collection")

  final class IllustrationRace(val sources: SourceService, val library: Granted.LibraryWrite) extends SharedCapability
  final class Race(val pictures: PictureService, val authority: Granted.MediaWrite) extends SharedCapability
  final class SelectionRace(val displays: DisplayService, val authority: Granted.MediaWrite) extends SharedCapability

  final case class World(
      sources: SourceService,
      conversion: ConversionService,
      notes: NoteImportService,
      assets: AssetService,
      pictures: PictureService,
      displays: DisplayService,
      reads: ReadService,
      figures: FigureService,
      illustrations: IllustrationService,
      transactions: SharedTransactor & Savepoints,
      imports: ImportService,
      openLibrary: OpenLibraryService,
      sourcePictures: SourcePictures,
      cover: CoverService,
      coverCandidates: CoverCandidates,
      database: Option[DatabaseSettings] = None
  ):
    def upload(source: Asset.Source, provider: Asset.Provider, key: Asset.Key, bytes: Bytes, creator: Creator)(using
        Granted.MediaWrite
    ): Either[Problems, Asset] =
      val thumbnails = new NewFigure.Thumbnails:
        def thumbnail(figure: NewFigure): Either[Problems, NewFigure] =
          Left(NonEmptyVector.one(CoverService.Problem.NotImage))
      cover.upload(source, provider, key, bytes, creator, CoverFiles(Bytes.Limit(1024L), thumbnails))

  def place: PictureTarget = PictureTarget.Place(PictureTarget.Id("zq_place"))
  def event: PictureTarget = PictureTarget.Event(PictureTarget.Id("zq_event"))
  def orderedTargets: Vector[PictureTarget] = Vector(
    PictureTarget.Id("zq_A"),
    PictureTarget.Id("zq_a"),
    PictureTarget.Id("zq_á"),
    PictureTarget.Id("zq_\ue000"),
    PictureTarget.Id("zq_𐎀")
  ).map(PictureTarget.Place(_))

  def locations: Map[PictureTarget, TargetFacts.Location] = Map(
    place -> TargetFacts.Location(
      Asset.Period
        .from(start = Some(Year(-1600L)), end = Some(Year(-1200L)))
        .getOrElse(throw IllegalStateException("period")),
      Some(geometry(lat = Place.Lat(40.0), lon = Place.Lon(34.5)))
    ),
    event -> TargetFacts.Location(Asset.Period.open, Some(geometry(lat = Place.Lat(39.2), lon = Place.Lon(35.5))))
  ) ++ orderedTargets.map(_ -> TargetFacts.Location(Asset.Period.open, None)).toMap

  def provider(owner: Asset.Provider, key: Asset.Key, tag: Int): ProviderAsset =
    ProviderAsset(
      owner,
      key,
      figure(if tag == 1 then Name("provider.png") else Name("provider-next.png"), tag),
      None,
      if tag == 1 then Rights(Some(Licence.Statement("CC0-1.0")), None, None, None)
      else
        Rights(
          Some(Licence.Statement("CC-BY-4.0")),
          Some(Licence.Url("https://creativecommons.org/licenses/by/4.0/")),
          Some(Attribution.Author("Synthetic collection")),
          Some(Attribution.Credit("Synthetic credit"))
        )
      ,
      page = if tag == 1 then Asset.Url("https://example.test/picture") else Asset.Url("https://example.test/next"),
      original = if tag == 1 then Some(Asset.Url("https://example.test/original")) else None,
      kind = Some(if tag == 1 then Asset.Kind.Photo else Asset.Kind.Map)
    )

  def geometry(lat: Place.Lat, lon: Place.Lon): Asset.Geometry = Asset.Geometry.point(Place.Point(lat = lat, lon = lon))

  def key: Citekey = Citekey("zqfig2001_tell")
  def source: Asset.Source = Asset.Source.lift.carried(key)
  def creator: Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))

  def figure(name: Name, tag: Int): NewFigure =
    NewFigure(name, Mime("image/png"), Bytes.from(Vector(tag.toByte, 42.toByte)), None, None)

  def patch(asset: Asset, start: Option[Year] = None, end: Option[Year] = None): Asset.Patch =
    Asset.Patch(
      revision = asset.revision,
      kind = Some(Some(Asset.Kind.Plan)),
      caption = Some(Some(Asset.Caption("A plan"))),
      statement = Some(Some(Licence.Statement("CC0-1.0"))),
      geometry = None,
      start = start.map(Some(_)),
      end = end.map(Some(_))
    )

  def written: Put = Put(
    title = Source.Title("Synthetic figures"),
    authors = Vector.empty,
    doi = None,
    year = None,
    venue = None,
    status = None,
    topics = Vector.empty,
    regions = Vector.empty,
    tags = Vector.empty,
    period = None,
    summary = None,
    body = None,
    notes = None,
    citedBy = None,
    influential = None,
    provenance = None,
    calibre = None,
    findings = Vector.empty,
    edges = Vector.empty
  )
