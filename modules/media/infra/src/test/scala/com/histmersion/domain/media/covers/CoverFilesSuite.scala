package com.histmersion
package domain.media.covers

import domain.kernel.problem.Problems
import domain.media.assets.{Asset, Bytes, Mime, Name, NewFigure}
import util.nonempty.NonEmptyVector

import munit.FunSuite

import java.util.concurrent.atomic.AtomicInteger

final class CoverFilesSuite extends FunSuite:
  test("cover preparation measures headers and retains converter bytes and dimensions"):
    val thumbnails = new NewFigure.Thumbnails:
      def thumbnail(figure: NewFigure): Either[Problems, NewFigure] = Right(
        NewFigure(
          figure.name,
          Mime("image/jpeg"),
          Bytes.from(Vector[Byte](9)),
          Some(NewFigure.Width(16)),
          Some(NewFigure.Height(12))
        )
      )
    val png = Vector[Byte](0x89.toByte, 'P', 'N', 'G') ++ Vector.fill[Byte](15)(0) ++ Vector[Byte](40, 0, 0, 0, 30)
    val files = CoverFiles(Bytes.Limit(1024L), thumbnails)
    val picture = files.prepare(Asset.Key("42"), Bytes.from(png)).toOption.get
    assertEquals(picture.figure.width, Some(NewFigure.Width(40)))
    assertEquals(picture.figure.height, Some(NewFigure.Height(30)))
    val thumbnail = files.thumbnail(Asset.Key("42"), picture.figure)
    assertEquals(thumbnail.map(_.bytes), Some(Bytes.from(Vector[Byte](9))))
    assertEquals(thumbnail.flatMap(_.width), Some(NewFigure.Width(16)))
    assertEquals(thumbnail.flatMap(_.height), Some(NewFigure.Height(12)))
    assertEquals(picture.figure.name, Name("cover-calibre-42.png"))

  test("refused files never reach the converter and failed thumbnails keep the original"):
    val calls = AtomicInteger(0)
    val thumbnails = new NewFigure.Thumbnails:
      def thumbnail(figure: NewFigure): Either[Problems, NewFigure] =
        val _ = calls.incrementAndGet()
        Left(NonEmptyVector.one(CoverService.Problem.NotImage))
    val files = CoverFiles(Bytes.Limit(12L), thumbnails)
    Vector(Vector.empty[Byte], Vector[Byte](1, 2), Vector.fill[Byte](13)(1)).foreach { bytes =>
      assert(files.prepare(Asset.Key("42"), Bytes.from(bytes)).isLeft)
    }
    assertEquals(calls.get(), 0)
    val kept = files.prepare(Asset.Key("42"), Bytes.from(Vector[Byte]('G', 'I', 'F'))).toOption.get
    assertEquals(kept.thumbnail, None)
    assertEquals(kept.figure.mime, Mime("image/gif"))
    assertEquals(files.thumbnail(Asset.Key("42"), kept.figure), None)
    assertEquals(calls.get(), 1)
