package com.histmersion
package server

import config.library.OcrConfig
import domain.library.ingest.{Converter, HttpConversion, Originals, Upload}
import domain.library.sources.Body
import domain.media.assets.{Bytes, FigureHeader, Mime, Name, NewFigure}
import kernel.boundary.converter.Conversion
import util.http.{Http, Response, Status, Url}
import util.identity.Ids
import util.nonempty.NonEmptyVector
import util.runtime.Live
import util.storage.Content

import munit.FunSuite
import org.ekrich.config.ConfigFactory

import java.util.Random
import java.util.concurrent.atomic.AtomicReference

final class ConvertedFiguresSuite extends FunSuite:
  private def image(name: Conversion.Image.Name, encoded: Conversion.Image.Base64): Conversion.Image =
    Conversion.Image(
      name,
      Conversion.Image.Mime("application/custom"),
      encoded,
      width = Some(Conversion.Image.Dimension(700)),
      height = None
    )

  test("inline conversion payloads preserve order, MIME and supplied dimensions under the inclusive asset cap"):
    val limit = AtomicReference(Bytes.Limit(3L))
    val live = new Live[Bytes.Limit]:
      def current: Bytes.Limit = limit.get()
    val figures = HttpConversion.Figures(live, FigureHeader)
    val images = Vector(
      image(Conversion.Image.Name("z.png"), Conversion.Image.Base64("AQID")),
      image(Conversion.Image.Name("folder/a b.bin"), Conversion.Image.Base64("BAU="))
    )
    val selected = figures.read(images).fold(problems => fail(problems.toString), identity)
    assertEquals(selected.map(_.name), Vector(Name("z.png"), Name("a-b.bin")))
    assertEquals(selected.map(_.mime), Vector(Mime("application/custom"), Mime("application/custom")))
    assertEquals(selected.map(_.width), Vector(Some(NewFigure.Width(700)), Some(NewFigure.Width(700))))
    assertEquals(selected.map(_.height), Vector(None, None))
    assertEquals(selected.map(_.bytes), Vector(Bytes.from(Vector[Byte](1, 2, 3)), Bytes.from(Vector[Byte](4, 5))))
    limit.set(Bytes.Limit(2L))
    assertEquals(
      figures.read(images),
      Left(NonEmptyVector.one(Converter.Problem.UnusableFigure(Name("z.png"), Bytes.Size(3L), Bytes.Limit(2L))))
    )

  test("file discovery selects only image filenames with nonempty bounded bytes in safe name order"):
    val selected = NewFigure.select(
      Vector(
        FigureHeader.file(Name("z.png"), Bytes.from(Vector[Byte](1, 2, 3))),
        FigureHeader.file(Name("a b.jpg"), Bytes.from(Vector[Byte](4, 5))),
        FigureHeader.file(Name("no.txt"), Bytes.from(Vector[Byte](1))),
        FigureHeader.file(Name("empty.png"), Bytes.from(Vector.empty)),
        FigureHeader.file(Name("large.png"), Bytes.from(Vector[Byte](1, 2, 3, 4)))
      ),
      Bytes.Limit(3L)
    )
    assertEquals(selected.map(_.name), Vector(Name("a-b.jpg"), Name("z.png")))
    assertEquals(selected.map(_.mime), Vector(Mime("image/jpeg"), Mime("image/png")))

  test("unreadable, empty and oversized inline payloads refuse the whole conversion before publication"):
    val figures = HttpConversion.Figures(Live.fixed(Bytes.Limit(3L)), FigureHeader)
    val first = image(Conversion.Image.Name("ok.png"), Conversion.Image.Base64("AQID"))
    assertEquals(
      figures.read(Vector(first, image(Conversion.Image.Name("bad.png"), Conversion.Image.Base64("%%%")))),
      Left(NonEmptyVector.one(Converter.Problem.Unreadable))
    )
    assertEquals(
      figures.read(Vector(first, image(Conversion.Image.Name("empty.png"), Conversion.Image.Base64("")))),
      Left(NonEmptyVector.one(Converter.Problem.UnusableFigure(Name("empty.png"), Bytes.Size(0L), Bytes.Limit(3L))))
    )
    assertEquals(
      figures.read(
        Vector(first, image(Conversion.Image.Name("folder/large.png"), Conversion.Image.Base64("AQIDBA==")))
      ),
      Left(NonEmptyVector.one(Converter.Problem.UnusableFigure(Name("large.png"), Bytes.Size(4L), Bytes.Limit(3L))))
    )

  test("the HTTP conversion adapter retains every admitted payload with its converted body and image count"):
    val http = Http.scripted(request =>
      Right(
        Response(
          Status(200),
          Vector.empty,
          Content.utf8(
            if request.url == Url("http://converter.test/inspect") then """{"pages":1,"scanned":0}"""
            else
              """{"markdown":"Converted ![](picture.png)","pages":1,"images":[{"name":"picture.png","mime":"image/png","base64":"AQID"},{"name":"file.bin","mime":"application/custom","base64":"BAU=","width":2}]}"""
          )
        )
      )
    )
    val settings = OcrConfig
      .settings(ConfigFactory.parseString(LibraryOracleServer.bundled).resolve())
      .fold(problem => fail(problem.toString), _.converter.settings.at(Url("http://converter.test")))
    val conversion = HttpConversion(
      http,
      settings,
      Ids(TestComposition.clock, Random(19)),
      HttpConversion.Figures(Live.fixed(Bytes.Limit(1024L)), FigureHeader)
    )
    val original = Originals.Download(Upload.Name("input.pdf"), Upload.Bytes.lift.carried(Bytes.from(Vector[Byte](1))))
    val document =
      conversion.convert(original, Converter.Quality.Fast).fold(problems => fail(problems.toString), identity)
    assertEquals(document.body, Body.Text("Converted ![](picture.png)"))
    assertEquals(document.images, Converter.Images(2))
    assertEquals(
      document.figures,
      Vector(
        NewFigure(Name("picture.png"), Mime("image/png"), Bytes.from(Vector[Byte](1, 2, 3)), None, None),
        NewFigure(
          Name("file.bin"),
          Mime("application/custom"),
          Bytes.from(Vector[Byte](4, 5)),
          Some(NewFigure.Width(2)),
          None
        )
      )
    )
