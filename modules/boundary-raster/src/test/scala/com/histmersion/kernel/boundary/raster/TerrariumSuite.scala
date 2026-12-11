package com.histmersion
package kernel.boundary.raster

import munit.FunSuite

final class TerrariumSuite extends FunSuite:
  private def budget: Raster.Budget = Raster.Budget(64)

  private def image(width: Int, height: Int, pixels: Vector[Int]): Raster =
    Raster
      .from(width = width, height = height, pixels = pixels.map(Raster.Pixel.argb), budget = budget)
      .getOrElse(fail("image"))

  private def child(depth: Int, column: Long, row: Long): Terrarium.Descendant =
    Terrarium.Descendant.from(depth, column = column, row = row).getOrElse(fail("descendant"))

  private def pixels(image: Raster): Vector[Int] = image.pixels.map(Raster.Pixel.int)

  test("render signed and fractional elevations with Terrarium channel carries and range clamping"):
    val heights = Vector(-40000f, -1.5f, 0f, 255.99609375f, 256f, 40000f)
    val found = Terrarium
      .render(Raster.Width(3), Raster.Height(2), heights.map(Terrarium.Elevation.of), budget)
      .fold(problem => fail(problem.toString), identity)
    assertEquals(pixels(found), Vector(0xff000000, 0xff7ffe80, 0xff800000, 0xff80ffff, 0xff810000, 0xfffffffe))
    assertEquals(
      found.pixels.map(pixel => Terrarium.Elevation.metres(Terrarium.elevation(pixel))),
      Vector(-32768f, -1.5f, 0f, 255.99609375f, 256f, 32767.9921875f)
    )

  test("rendering refuses non-finite elevations, inconsistent dimensions and exhausted pixel budgets"):
    Vector(Float.NaN, Float.PositiveInfinity, Float.NegativeInfinity).foreach { value =>
      assertEquals(
        Terrarium.render(Raster.Width(1), Raster.Height(1), Vector(Terrarium.Elevation.of(value)), budget),
        Left(Raster.Problem.Layout)
      )
    }
    assertEquals(
      Terrarium.render(Raster.Width(2), Raster.Height(1), Vector(Terrarium.Elevation.of(0f)), budget),
      Left(Raster.Problem.Layout)
    )
    assertEquals(
      Terrarium.render(Raster.Width(9), Raster.Height(9), Vector.empty, budget),
      Left(Raster.Problem.BudgetExceeded)
    )

  test("bilinear interpolation follows height across the red and green channel carry"):
    val source = image(width = 2, height = 2, pixels = Vector(0xff7fff00, 0xff800100, 0xff7fff00, 0xff800100))
    val found = Terrarium.resample(source, child(1, column = 0L, row = 0L), budget).getOrElse(fail("resample"))
    assertEquals(pixels(found), Vector(0xff7fff00, 0xff7fff80, 0xff7fff00, 0xff7fff80))

  test("pixel centres and both axes select the lower-right descendant"):
    val source = image(width = 2, height = 2, pixels = Vector(0xff800000, 0xff800200, 0xff800400, 0xff800600))
    val found = Terrarium.resample(source, child(1, column = 1L, row = 1L), budget).getOrElse(fail("resample"))
    assertEquals(pixels(found), Vector(0xff800480, 0xff8004ff, 0xff80057f, 0xff8005ff))

  test("absolute descendant coordinates wrap within their ancestor"):
    val source = image(width = 2, height = 2, pixels = Vector(0xff800000, 0xff800200, 0xff800400, 0xff800600))
    assertEquals(
      Terrarium.resample(source, child(2, column = 1L, row = 2L), budget),
      Terrarium.resample(source, child(2, column = 13L, row = 18L), budget)
    )

  test("constant height survives every supported zoom depth"):
    val source = image(width = 4, height = 4, pixels = Vector.fill(16)(0xff807b80))
    (1 to 30).foreach { depth =>
      val found = Terrarium.resample(source, child(depth, column = 3L, row = 7L), budget).getOrElse(fail("resample"))
      assertEquals(pixels(found), Vector.fill(16)(0xff807b80))
    }

  test("rectangular and single-pixel rasters stay within their bounds"):
    val source = image(width = 3, height = 1, pixels = Vector.fill(3)(0xff800140))
    val found = Terrarium.resample(source, child(1, column = 1L, row = 1L), budget).getOrElse(fail("resample"))
    assertEquals((found.width, found.height), (source.width, source.height))
    assertEquals(pixels(found), Vector.fill(3)(0xff800140))
    val point = image(width = 1, height = 1, pixels = Vector(0xff800140))
    assertEquals(Terrarium.resample(point, child(1, column = 0L, row = 0L), budget), Right(point))

  test("resampling discards source alpha as opaque terrain output"):
    val source = image(width = 2, height = 2, pixels = Vector.fill(4)(0x00800140))
    val found = Terrarium.resample(source, child(1, column = 0L, row = 0L), budget).getOrElse(fail("resample"))
    assertEquals(pixels(found), Vector.fill(4)(0xff800140))

  test("an output exceeding the caller's pixel budget is refused before generation"):
    val source = image(width = 2, height = 2, pixels = Vector.fill(4)(0xff800000))
    assertEquals(
      Terrarium.resample(source, child(1, column = 0L, row = 0L), Raster.Budget(3)),
      Left(Raster.Problem.BudgetExceeded)
    )

  test("invalid depth and negative coordinates do not construct a descendant"):
    Vector(0, -1, 31, Int.MaxValue).foreach(depth =>
      assert(Terrarium.Descendant.from(depth, column = 0L, row = 0L).isLeft)
    )
    assert(Terrarium.Descendant.from(1, column = -1L, row = 0L).isLeft)
    assert(Terrarium.Descendant.from(1, column = 0L, row = -1L).isLeft)
