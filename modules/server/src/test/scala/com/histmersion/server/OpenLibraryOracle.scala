package com.histmersion
package server

import api.media.covers.MediaCovers
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.media.assets.{Asset, Bytes, DisplayedPicture, MediaRole, NewFigure, PictureTarget}
import domain.media.covers.{
  CoverCandidates,
  CoverChoice,
  CoverFiles,
  CoverReports,
  CoverRun,
  CoverService,
  OpenLibrary,
  OpenLibraryService,
  SourcePictures
}
import domain.media.figures.FigurePick
import domain.media.imports.{MediaHttp, MediaRequests}
import kernel.boundary.text.Show.shown
import util.http.{Client, Header, Http, Response, Status}
import util.storage.Content

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.Assertions

import java.nio.charset.StandardCharsets.UTF_8
import java.time.Duration
import java.util.concurrent.atomic.AtomicReference

import scala.io.Source

object OpenLibraryOracle extends Assertions:
  private def loaded[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)

  private def original: String =
    val source = Source.fromResource("oracle/media/imports.txt")
    try source.mkString
    finally source.close()

  private def field(value: Json, name: String): Json = value.asObject.flatMap(_(name)).getOrElse(fail(s"no $name"))
  private def string(value: Json, name: String): String = field(value, name).asString.getOrElse(fail(s"no $name text"))

  def replay(world: AssetServiceContract.World, rules: FigurePick.Rules)(using
      Granted.LibraryWrite,
      Granted.MediaWrite
  ): Unit =
    val oracle = original
    val reports = "(?ms)^## covers: .*?^report: (\\{.*?^\\})".r
      .findAllMatchIn(oracle)
      .map(found => readFromString[MediaCovers.Report](Option(found.group(1)).getOrElse(fail("no report"))))
      .toVector
    assertEquals(reports.size, 4)
    val creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Internal))
    val keys = Vector(
      CoverCandidates.Keys(Asset.Source("zqol2000_a"), Some(CoverChoice.Isbn("9780000000001")), None, None),
      CoverCandidates.Keys(Asset.Source("zqol2000_b"), Some(CoverChoice.Isbn("9780000000009")), None, None)
    )
    val named = Asset.Source("zqmt2020_x")
    val sources = keys.map(_.source) :+ named
    sources.foreach(source =>
      val _ = loaded(world.sources.put(Citekey.lift.parsed(source).toOption.get, AssetServiceContract.written, creator))
    )
    val before = sources.map(source => loaded(world.sources.get(Citekey.lift.parsed(source).toOption.get)))
    val candidates = new CoverCandidates:
      def calibre(query: CoverCandidates.Query): Either[Problems, Vector[CoverCandidates.Keys]] = Right(Vector.empty)
      def covers(query: CoverCandidates.Query): Either[Problems, Vector[CoverCandidates.Keys]] =
        Right(keys.filter(key => query.only.forall(_ == key.source)))
      def illustrations(query: CoverCandidates.Query): Either[Problems, Vector[Asset.Source]] = Right(Vector.empty)
    val local = new SourcePictures.Local:
      def acquire(source: Asset.Source, mode: OpenLibraryService.Mode, creator: Creator, files: CoverService.Files^)(
          using Granted.MediaWrite
      ): Either[Problems, SourcePictures.Local.Result] =
        Right(SourcePictures.Local.Result.Missing(Vector.empty, None, OpenLibraryService.Check.none))
    val thumbnails = new NewFigure.Thumbnails:
      def thumbnail(figure: NewFigure): Either[Problems, NewFigure] = fail("Open Library has its own thumbnails")
    val requests = AtomicReference(Vector.empty[String])
    val http = Http.scripted { request =>
      val url = request.url.shown
      val _ = requests.updateAndGet(_ :+ url)
      assert(url.startsWith("https://covers.openlibrary.org/b/isbn/"), url)
      if url.contains("9780000000009") then Right(Response(Status(404), Vector.empty, Content.utf8("")))
      else
        Right(
          Response(
            Status(200),
            Vector(Header(Header.Name("Content-Type"), Header.Value("image/jpeg"))),
            Content.from((Vector[Byte](-1, -40, -1) ++ s"cover $url".getBytes(UTF_8).toVector).iterator)
          )
        )
    }
    val waiting = new MediaHttp.Wait:
      def pause(period: Duration): Unit = fail("the original cover fixture has no retries")
    val fetch = CoverFiles.Remote(
      OpenLibrary.Settings(
        OpenLibrary.BaseUrl("https://covers.openlibrary.org"),
        OpenLibrary.BaseUrl("https://openlibrary.org"),
        OpenLibrary.Size("L"),
        OpenLibrary.Size("M")
      ),
      Bytes.Limit(1024L),
      MediaHttp(
        http,
        MediaRequests(
          MediaRequests.Interval(0L),
          Client.Seconds(30L),
          MediaRequests.Attempt(0),
          MediaRequests.Seconds(60L),
          MediaRequests.Redirects(5)
        ),
        TestComposition.clock,
        waiting
      )
    )
    val run = CoverRun(
      candidates,
      world.assets,
      world.displays,
      world.sourcePictures,
      world.illustrations,
      local,
      CoverFiles(Bytes.Limit(1024L), thumbnails),
      fetch,
      rules,
      thumbnails
    )
    val control = new CoverRun.Control:
      def stop: Option[CoverRun.Stop] = None
      def progress(report: CoverRun.Report): Either[Problems, Unit] = Right(())
    val scenarios = Vector(
      (None, None, OpenLibraryService.Mode.Preview),
      (Some(keys.head.source), None, OpenLibraryService.Mode.Apply),
      (Some(keys(1).source), None, OpenLibraryService.Mode.Apply),
      (Some(named), Some(CoverChoice.Isbn("9780000000003")), OpenLibraryService.Mode.Apply)
    )
    scenarios.zipWithIndex.foreach { (scenario, index) =>
      val request = CoverRun.Request(
        CoverCandidates.Query(scenario._1, CoverCandidates.Refresh.Reuse, CoverCandidates.Limit(50)),
        scenario._3,
        covers = CoverRun.Include.Yes,
        illustrations = CoverRun.Include.No,
        scenario._2,
        creator
      )
      loaded(run.run(request, control)) match
        case CoverRun.Outcome.Finished(report) =>
          assertEquals(CoverReports(ServerAnswers()).report(request, report), reports(index))
        case CoverRun.Outcome.Paused(_) | CoverRun.Outcome.Cancelled(_) => fail("the original cover action stopped")
      if index == 0 then
        assertEquals(requests.get(), Vector.empty)
        assertEquals(loaded(world.imports.checks(Asset.Provider("open-library"))), Vector.empty)
        sources.foreach(source => assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)), None))
    }
    val trace = oracle
      .substring(oracle.indexOf("## covers: dry run"), oracle.indexOf("## stored"))
      .linesIterator
      .filter(_.startsWith("GET "))
      .map(_.stripPrefix("GET "))
      .toVector
    assertEquals(requests.get(), trace)
    val rows = oracle
      .substring(oracle.indexOf("# rows"))
      .linesIterator
      .filter(_.startsWith("{ "))
      .map(line => readFromString[Json](line)(using JsonCodec.jsonValueCodec))
      .filter(row => row.asObject.flatMap(_("provider")).flatMap(_.asString).contains("open-library"))
      .filter(_.asObject.flatMap(_("provider_key")).nonEmpty)
      .toVector
    assertEquals(rows.size, 2)
    Vector(keys.head.source, named).foreach { source =>
      val asset = loaded(world.displays.sourcePicture(source, MediaRole.Cover)).getOrElse(fail("no stored cover"))
      val (provider, key, page, image) = asset.origin match
        case Asset.Origin.Provider(provider, key, page, image) => (provider, key, page, image)
        case _                                                 => fail("not a provider picture")
      val row = rows.find(row => string(row, "provider_key") == key.shown).getOrElse(fail("no original cover row"))
      assertEquals(asset.figure.name.shown, string(row, "name"))
      assertEquals(asset.figure.mime.shown, string(row, "mime"))
      assertEquals(Bytes.sha256(asset.figure.bytes).shown, string(row, "sha256"))
      assertEquals(asset.kind, Some(Asset.Kind.Photo))
      assertEquals(asset.caption, None)
      assertEquals(asset.rights.statement, None)
      assertEquals(asset.rights.url, None)
      assertEquals(asset.rights.author, None)
      assertEquals(asset.rights.credit.map(_.shown), Some(string(row, "credit")))
      assertEquals(asset.geometry, None)
      assertEquals(asset.period, Asset.Period.open)
      assertEquals(asset.provenance.creator, creator)
      assertEquals(provider, Asset.Provider("open-library"))
      assertEquals(page.map(_.shown), Some(string(row, "source_url")))
      assertEquals(image.map(_.shown), Some(string(row, "original_url")))
      val thumbnail = loaded(world.pictures.thumbnail(asset.uid))
      assertEquals(Bytes.sha256(thumbnail.bytes).shown, string(row, "thumbSha"))
      assertEquals(thumbnail.width, None)
      assertEquals(thumbnail.height, None)
      assertEquals(
        loaded(world.displays.links(asset.uid)),
        Vector(
          DisplayedPicture(
            asset.uid,
            PictureTarget.Source(source),
            MediaRole.Cover,
            Some(DisplayedPicture.Property("isbn")),
            None,
            DisplayedPicture.Rank(0),
            None
          )
        )
      )
    }
    assertEquals(loaded(world.displays.sourcePicture(keys(1).source, MediaRole.Cover)), None)
    val checks = loaded(world.imports.checks(Asset.Provider("open-library")))
    assertEquals(
      checks.map(check => (check.target.key.shown, check.found.shown, check.qid)),
      Vector(
        (named.shown, "1", None),
        (keys.head.source.shown, "1", None),
        (keys(1).source.shown, "0", None)
      )
    )
    assertEquals(sources.map(source => loaded(world.sources.get(Citekey.lift.parsed(source).toOption.get))), before)
