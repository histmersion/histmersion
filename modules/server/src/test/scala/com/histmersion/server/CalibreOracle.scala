package com.histmersion
package server

import api.media.covers.MediaCovers
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.sources.Source
import domain.media.assets.{Asset, Bytes, DisplayedPicture, MediaRole, Mime, NewFigure, PictureTarget}
import domain.media.covers.{
  CoverCandidates,
  CoverChoice,
  CoverFiles,
  CoverReports,
  CoverRun,
  OpenLibrary,
  OpenLibraryService,
  SourcePictures
}
import domain.media.figures.FigurePick
import kernel.boundary.text.Show.shown
import plugin.api.{SourceCollection, SourceFetcher}

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import hearth.kindlings.optics.syntax.*
import munit.Assertions

import java.nio.charset.StandardCharsets.UTF_8

import scala.io.Source as TextSource

object CalibreOracle extends Assertions:
  private def loaded[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)

  def collection: AssetServiceContract.LocalCollection =
    val pictures: Map[SourceCollection.Id, (Option[SourceFetcher.File], Option[SourceCollection.Item])] =
      MediaOracle.captures
        .filter(capture => capture.database == "cal" && capture.request.method == "PUT")
        .map { capture =>
          val id =
            if capture.request.path.endsWith("key=1") then SourceCollection.Id("1")
            else if capture.request.path.endsWith("key=5") then SourceCollection.Id("5")
            else fail("unexpected original Calibre upload")
          id -> (
            Some(
              SourceFetcher.File(
                SourceFetcher.File.Source("Calibre oracle"),
                None,
                SourceFetcher.File.Bytes.of(IArray.from(MediaOracle.checked(capture.request.body))),
                SourceFetcher.File.Extension("jpeg"),
                None
              )
            ),
            None
          )
        }
        .toMap
    val empty = AssetServiceContract.collectionItem(isbn = None, oclc = None)
    AssetServiceContract.LocalCollection(
      Right(None),
      entries = pictures.updated(SourceCollection.Id("2"), (None, Some(empty)))
    )

  private def field(value: Json, name: String): Json = value.asObject.flatMap(_(name)).getOrElse(fail(s"no $name"))
  private def string(value: Json, name: String): String = field(value, name).asString.getOrElse(fail(s"no $name text"))

  def replay(world: AssetServiceContract.World, rules: FigurePick.Rules, local: SourcePictures.Local^)(using
      Granted.LibraryWrite,
      Granted.MediaWrite
  ): Unit =
    val text = TextSource.fromResource("oracle/media/covers.txt")
    val oracle = try text.mkString
    finally text.close()
    val reports = "(?ms)^report: (\\{.*?^\\})".r
      .findAllMatchIn(oracle)
      .map(found => readFromString[MediaCovers.Report](Option(found.group(1)).getOrElse(fail("no report"))))
      .toVector
    assertEquals(reports.size, 4)
    val creator = Creator.Unattributed(Creator.Surface.Rest)
    val sources = Vector(
      Citekey("zqcal0000_gone") -> Source.CalibreId("99"),
      Citekey("zqcal1956_linear") -> Source.CalibreId("2"),
      Citekey("zqcal1998_hittite") -> Source.CalibreId("5"),
      Citekey("zqcal2019_tin") -> Source.CalibreId("1")
    )
    sources.foreach { (key, id) =>
      val _ = loaded(world.sources.put(key, AssetServiceContract.written.modify(_.calibre).setTo(Some(id)), creator))
    }
    val thumbnails = new NewFigure.Thumbnails:
      def thumbnail(figure: NewFigure): Either[Problems, NewFigure] = Right(
        NewFigure(
          figure.name,
          Mime("image/jpeg"),
          Bytes.from(Vector[Byte](-1, -40, -1) ++ s"thumb:${figure.name.shown}:330".getBytes(UTF_8).toVector),
          Some(NewFigure.Width(330)),
          Some(NewFigure.Height(247))
        )
      )
    val fetch = new OpenLibrary.Fetch:
      def picture(key: CoverChoice.Key): Either[Problems, OpenLibrary.Download] =
        fail("the Calibre-only sequence asked Open Library")
    val run = CoverRun(
      world.coverCandidates,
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
    var stored = Vector.empty[Asset]
    reports.zipWithIndex.foreach { (expected, index) =>
      val request = CoverRun.Request(
        CoverCandidates.Query(
          Option.when(index == 3)(Asset.Source("zqcal2019_tin")),
          if index == 3 then CoverCandidates.Refresh.Refresh else CoverCandidates.Refresh.Reuse,
          CoverCandidates.Limit(50)
        ),
        if index == 0 then OpenLibraryService.Mode.Preview else OpenLibraryService.Mode.Apply,
        covers = CoverRun.Include.Yes,
        illustrations = CoverRun.Include.No,
        None,
        creator,
        CoverRun.Providers(calibre = CoverRun.Include.Yes, openLibrary = CoverRun.Include.No)
      )
      loaded(run.run(request, control)) match
        case CoverRun.Outcome.Finished(report) =>
          assertEquals(CoverReports(ServerAnswers()).report(request, report), expected)
        case CoverRun.Outcome.Paused(_) | CoverRun.Outcome.Cancelled(_) => fail("the original Calibre action stopped")
      val pictures = sources.flatMap { (key, _) =>
        loaded(world.displays.sourcePicture(Asset.Source.lift.carried(key), MediaRole.Cover))
      }
      if index == 0 then assertEquals(pictures, Vector.empty)
      else
        assertEquals(pictures.size, 2)
        if index == 2 then assertEquals(pictures, stored)
        if index == 3 then assertEquals(pictures.map(_.uid), stored.map(_.uid))
      stored = pictures
      assertEquals(loaded(world.imports.checks(Asset.Provider("open-library"))), Vector.empty)
    }
    val rows = oracle
      .substring(oracle.indexOf("# rows"))
      .linesIterator
      .filter(_.startsWith("{ "))
      .map(line => readFromString[Json](line)(using JsonCodec.jsonValueCodec))
      .filter(_.asObject.flatMap(_("provider_key")).nonEmpty)
      .toVector
    assertEquals(rows.size, 2)
    stored.foreach { asset =>
      val key = asset.origin match
        case Asset.Origin.Provider(provider, key, page, image) =>
          assertEquals(provider, Asset.Provider("calibre"))
          assertEquals(page.map(_.shown), Some(s"calibre:book/${key.shown}"))
          assertEquals(image, None)
          key
        case Asset.Origin.Source(_, _, _) => fail("not a provider picture")
      val row = rows.find(row => string(row, "provider_key") == key.shown).getOrElse(fail("no original row"))
      assertEquals(Bytes.sha256(asset.figure.bytes).shown, string(row, "sha256"))
      assertEquals(asset.figure.name.shown, string(row, "name"))
      assertEquals(asset.figure.mime.shown, string(row, "mime"))
      assertEquals(asset.kind, Some(Asset.Kind.Photo))
      assertEquals(asset.rights.statement, None)
      assertEquals(asset.rights.credit.map(_.shown), Some(string(row, "credit")))
      assertEquals(asset.geometry, None)
      assertEquals(asset.period, Asset.Period.open)
      assertEquals(asset.provenance.creator, creator)
      val thumbnail = loaded(world.pictures.thumbnail(asset.uid))
      assertEquals(Bytes.sha256(thumbnail.bytes).shown, string(row, "thumbSha"))
      assertEquals(thumbnail.width, Some(NewFigure.Width(330)))
      assertEquals(thumbnail.height, Some(NewFigure.Height(247)))
      val source = sources.find((_, id) => id.shown == key.shown).getOrElse(fail("no source"))._1
      assertEquals(
        loaded(world.displays.links(asset.uid)),
        Vector(
          DisplayedPicture(
            asset.uid,
            PictureTarget.Source(Asset.Source.lift.carried(source)),
            MediaRole.Cover,
            Some(DisplayedPicture.Property("calibre")),
            None,
            DisplayedPicture.Rank(0),
            None
          )
        )
      )
    }
