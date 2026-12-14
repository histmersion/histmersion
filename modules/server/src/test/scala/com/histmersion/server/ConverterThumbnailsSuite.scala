package com.histmersion
package server

import domain.library.ingest.{Converter, HttpConversion}
import domain.media.assets.{Bytes, Mime, Name, NewFigure}
import kernel.boundary.converter.{Conversion, ConverterHttp}
import util.http.{Client, Http, Response, Status, Url}
import util.identity.Ids
import util.nonempty.NonEmptyVector
import util.storage.Content

import munit.FunSuite

import java.util.Random

final class ConverterThumbnailsSuite extends FunSuite:
  private def converter(body: String): HttpConversion.Thumbnails =
    HttpConversion.Thumbnails(
      ConverterHttp(
        Http.scripted(_ => Right(Response(Status(200), Vector.empty, Content.utf8(body)))),
        Conversion.Settings(
          Url("http://converter.test/"),
          Client.Seconds(30L),
          Conversion.Seconds(2L),
          Conversion.Seconds(8L),
          Conversion.Seconds(15L),
          Conversion.Dpi(150),
          Conversion.Pixels(2000)
        ),
        Ids(TestComposition.clock, Random(19))
      ),
      Conversion.Pixels(330),
      Client.Seconds(60L)
    )
  private val figure = NewFigure(Name("fixture.png"), Mime("image/png"), Bytes.from(Vector[Byte](9)), None, None)

  test("the media bridge preserves the name and converter bytes, MIME and dimensions"):
    val answer = converter("""{"mime":"image/webp","base64":"AQID","width":3,"height":2}""").thumbnail(figure)
    assertEquals(
      answer,
      Right(
        NewFigure(
          figure.name,
          Mime("image/webp"),
          Bytes.from(Vector[Byte](1, 2, 3)),
          Some(NewFigure.Width(3)),
          Some(NewFigure.Height(2))
        )
      )
    )

  test("malformed bytes, empty images, invalid dimensions and nonimage MIME return typed refusals"):
    Vector(
      """{"mime":"image/png","base64":"!","width":3,"height":2}""",
      """{"mime":"image/png","base64":"","width":3,"height":2}""",
      """{"mime":"image/png","base64":"AQID","width":0,"height":2}""",
      """{"mime":"image/png","base64":"AQID","width":3,"height":-1}""",
      """{"mime":"text/html","base64":"AQID","width":3,"height":2}"""
    ).foreach { response =>
      assertEquals(converter(response).thumbnail(figure), Left(NonEmptyVector.one(Converter.Problem.Unreadable)))
    }
