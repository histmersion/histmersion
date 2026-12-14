package com.histmersion
package domain.media.assets

import munit.FunSuite

final class IiifSuite extends FunSuite:
  private val source = Iiif.Extent(Iiif.Dimension(120), Iiif.Dimension(80))

  test("retain max, scale-up and the old full size refusal"):
    assertEquals(Iiif.Text.size(Iiif.Text("max")).flatMap(_.resolve(source)), Right(source))
    assertEquals(Iiif.Text.size(Iiif.Text("^max")).flatMap(_.resolve(source)), Right(source))
    Vector("full", "0,", ",0", "-1,2", "1,2,3", "!1,", "2147483648,").foreach { value =>
      assertEquals(Iiif.Text.size(Iiif.Text.of(value)), Left(Iiif.Problem.Size))
    }

  test("width, height, exact and best fit use master rounding"):
    Vector("60," -> (60, 40), ",20" -> (30, 20), "30,20" -> (30, 20), "!60,30" -> (45, 30)).foreach { (raw, expected) =>
      val actual = Iiif.Text.size(Iiif.Text.of(raw)).flatMap(_.resolve(source)).toOption.get
      assertEquals(Iiif.Dimension.int(actual.width) -> Iiif.Dimension.int(actual.height), expected)
    }

  test("clip pixels and preserve square as the legacy full alias"):
    val full = Iiif.Crop(Iiif.Coordinate(0), Iiif.Coordinate(0), width = source.width, height = source.height)
    assertEquals(Iiif.Text.region(Iiif.Text("square")).flatMap(_.resolve(source)), Right(full))
    val crop = Iiif.Text.region(Iiif.Text("-5,10,200,100")).flatMap(_.resolve(source))
    assertEquals(
      crop,
      Right(Iiif.Crop(Iiif.Coordinate(0), Iiif.Coordinate(10), Iiif.Dimension(120), Iiif.Dimension(70)))
    )
    assertEquals(Iiif.Text.region(Iiif.Text("120,0,1,1")).flatMap(_.resolve(source)), Left(Iiif.Problem.Outside))

  test("retain master's percentage region refusal and reject invalid pixel regions"):
    Vector(
      "pct:10,10,50,50",
      "pct:NaN,0,50,50",
      "pct:0,0,Infinity,50",
      "pct:100,0,50,50",
      "pct:0,0,0,1",
      "1,2,0,4",
      "nonsense"
    ).foreach { raw =>
      assertEquals(Iiif.Text.region(Iiif.Text.of(raw)), Left(Iiif.Problem.Region))
    }

  test("parse format before region, size and zero rotation"):
    assertEquals(Iiif.Text.format(Iiif.Text("default.JPEG")), Right(Iiif.Format.Jpeg))
    assertEquals(Iiif.Text.format(Iiif.Text("default.png")), Right(Iiif.Format.Png))
    assertEquals(Iiif.Text.format(Iiif.Text("default.tiff")), Left(Iiif.Problem.Format))
    assertEquals(Iiif.Text.format(Iiif.Text("other.jpg")), Left(Iiif.Problem.Format))
    assertEquals(Iiif.Text.rotation(Iiif.Text(" 0 ")), Right(()))
    assertEquals(Iiif.Text.rotation(Iiif.Text("90")), Left(Iiif.Problem.Rotation))
    assertEquals(
      Iiif.Text.request(Iiif.Text("nonsense"), Iiif.Text("full"), Iiif.Text("90"), Iiif.Text("default.tiff")),
      Left(Iiif.Problem.Format)
    )
