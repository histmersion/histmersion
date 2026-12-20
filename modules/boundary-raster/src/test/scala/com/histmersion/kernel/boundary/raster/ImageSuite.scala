package com.histmersion
package kernel.boundary.raster

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import scala.collection.immutable.ArraySeq

final class ImageSuite extends FunSuite:
  private val budget = Image.Budget(
    inputBytes = Image.ByteBudget(65536),
    inputPixels = Image.PixelBudget(4096L),
    outputPixels = Image.PixelBudget(4096L),
    outputBytes = Image.ByteBudget(65536)
  )
  private val crop = Image.Crop(Image.Coordinate(0), Image.Coordinate(0), Image.Dimension(4), Image.Dimension(3))
  private val extent = Image.Extent(Image.Dimension(4), Image.Dimension(3))
  private def png(raster: Raster): ArraySeq[Byte] = ArraySeq.from(Png.encode(raster, Png.Compression(1)))
  private def fixture: ArraySeq[Byte] =
    val pixels = Vector.tabulate(12)(n => Raster.Pixel.argb(if n % 2 == 0 then 0x0080ff20 else 0xff205080))
    png(Raster.from(width = 4, height = 3, pixels = pixels, budget = Raster.Budget(12)).toOption.get)

  test("measure reads the header's extent without decoding and agrees with the decoded extent"):
    assertEquals(Image.measure(fixture, budget), Right(extent))
    assertEquals(Image.measure(fixture, budget), Image.decode(fixture, budget).map(_.extent))
    Vector(Image.Format.Png, Image.Format.Jpeg).foreach { format =>
      val output = Image.Extent(Image.Dimension(7), Image.Dimension(5))
      val rendered = Image.decode(fixture, budget).flatMap(_.render(crop, output, format, budget)).toOption.get
      assertEquals(Image.measure(rendered, budget), Right(output))
    }

  test("decoding a region renders the same bytes as cropping the whole decoded image"):
    val wide = Image.Budget(
      inputBytes = Image.ByteBudget(1048576),
      inputPixels = Image.PixelBudget(1048576L),
      outputPixels = Image.PixelBudget(1048576L),
      outputBytes = Image.ByteBudget(1048576)
    )
    val pixels = Vector.tabulate(41 * 29) { n =>
      val (x, y) = (n % 41, n / 41)
      Raster.Pixel.argb(0xff000000 | ((x * 37 + y * 11) % 256) << 16 | ((x * x + y * 5) % 256) << 8 | (x ^ y) * 9 % 256)
    }
    val textured =
      png(Raster.from(width = 41, height = 29, pixels = pixels, budget = Raster.Budget(41 * 29)).toOption.get)
    val whole = Image.decode(textured, wide).toOption.get
    val jpeg = whole.render(whole.whole, whole.extent, Image.Format.Jpeg, wide).toOption.get
    val columns = Vector(
      (Image.Coordinate(0), Image.Dimension(41)),
      (Image.Coordinate(0), Image.Dimension(7)),
      (Image.Coordinate(13), Image.Dimension(20)),
      (Image.Coordinate(34), Image.Dimension(7)),
      (Image.Coordinate(40), Image.Dimension(1))
    )
    val rows = Vector(
      (Image.Coordinate(0), Image.Dimension(29)),
      (Image.Coordinate(0), Image.Dimension(3)),
      (Image.Coordinate(9), Image.Dimension(13)),
      (Image.Coordinate(28), Image.Dimension(1))
    )
    val crops = for
      (x, width) <- columns
      (y, height) <- rows
    yield Image.Crop(x = x, y = y, width = width, height = height)
    val sizes = Vector(
      Image.Extent(Image.Dimension(1), Image.Dimension(1)),
      Image.Extent(Image.Dimension(5), Image.Dimension(3)),
      Image.Extent(Image.Dimension(16), Image.Dimension(9)),
      Image.Extent(Image.Dimension(41), Image.Dimension(29)),
      Image.Extent(Image.Dimension(83), Image.Dimension(59))
    )
    Vector(textured, jpeg).foreach { source =>
      val decoded = Image.decode(source, wide).toOption.get
      crops.foreach { crop =>
        val region = Image.decode(source, wide, crop).toOption.get
        sizes.foreach { size =>
          Vector(Image.Format.Png, Image.Format.Jpeg).foreach { format =>
            assertEquals(
              region.render(region.whole, size, format, wide),
              decoded.render(crop, size, format, wide),
              clues(crop, size, format)
            )
          }
        }
      }
    }
    val outside = Image.Crop(Image.Coordinate(35), Image.Coordinate(0), Image.Dimension(7), Image.Dimension(29))
    assertEquals(Image.decode(textured, wide, outside).map(_.extent), Left(Image.Problem.Region))
    val negative = Image.Crop(Image.Coordinate(-1), Image.Coordinate(0), Image.Dimension(7), Image.Dimension(29))
    assertEquals(Image.decode(textured, wide, negative).map(_.extent), Left(Image.Problem.Region))

  test("measure answers a readable header whose pixels are cut off, which decode refuses"):
    val truncated = fixture.take(40)
    assertEquals(Image.measure(truncated, budget), Right(extent))
    assert(Image.decode(truncated, budget).isLeft)

  test("measure refuses what decode refuses before pixels"):
    assertEquals(Image.measure(ArraySeq.empty, budget), Left(Image.Problem.Corrupt))
    assertEquals(Image.measure(ArraySeq[Byte](1, 2, 3), budget), Left(Image.Problem.Unsupported))
    assertEquals(
      Image.measure(fixture, budget.modify(_.inputBytes).setTo(Image.ByteBudget(1))),
      Left(Image.Problem.Budget)
    )
    assertEquals(
      Image.measure(fixture, budget.modify(_.inputPixels).setTo(Image.PixelBudget(1L))),
      Left(Image.Problem.Budget)
    )

  test("decode, crop, bilinear scale and encode PNG and JPEG without retained mutable pixels"):
    val image = Image.decode(fixture, budget).toOption.get
    assertEquals(image.extent, extent)
    val cropped = crop.modify(_.x).setTo(Image.Coordinate(1)).modify(_.width).setTo(Image.Dimension(2))
    val output = Image.Extent(Image.Dimension(8), Image.Dimension(6))
    Vector(Image.Format.Png, Image.Format.Jpeg).foreach { format =>
      val bytes = image.render(cropped, output, format, budget).toOption.get
      assertEquals(Image.decode(bytes, budget).map(_.extent), Right(output))
      assertEquals(image.render(cropped, output, format, budget), Right(bytes))
    }
    assertEquals(image.extent, extent)

  test("transparent PNG composites onto white for JPEG"):
    val image = Image.decode(fixture, budget).toOption.get
    val bytes = image.render(crop, extent, Image.Format.Jpeg, budget).toOption.get
    assertEquals(bytes.take(2).toVector, Vector(0xff.toByte, 0xd8.toByte))
    val rendered = image.render(crop, extent, Image.Format.Png, budget).toOption.get
    val raster = Png.decode(rendered.toVector, Raster.Budget(12)).toOption.get
    assertEquals(Raster.Pixel.int(raster.pixels.head) >>> 24, 0)
    assertEquals(Raster.Pixel.int(raster.pixels(1)) >>> 24, 255)
    val transparent = Raster
      .from(width = 4, height = 3, pixels = Vector.fill(12)(Raster.Pixel.argb(0)), budget = Raster.Budget(12))
      .toOption
      .get
    val clear = Image.decode(png(transparent), budget).toOption.get
    val jpeg = clear.render(crop, extent, Image.Format.Jpeg, budget).toOption.get
    val decoded = Image.decode(jpeg, budget).toOption.get.render(crop, extent, Image.Format.Png, budget).toOption.get
    val white = Png.decode(decoded.toVector, Raster.Budget(12)).toOption.get
    assert(white.pixels.forall(pixel => Raster.Pixel.int(pixel) == 0xffffffff))

  test("bilinear interpolation mixes the midpoint and cropped pixels use their local origin"):
    val pixels = Vector(Raster.Pixel.argb(0xffff0000), Raster.Pixel.argb(0xff0000ff))
    val source = Raster.from(width = 2, height = 1, pixels = pixels, budget = Raster.Budget(2)).toOption.get
    val image = Image.decode(png(source), budget).toOption.get
    val full = Image.Crop(Image.Coordinate(0), Image.Coordinate(0), Image.Dimension(2), Image.Dimension(1))
    val scaled = Image.Extent(Image.Dimension(3), Image.Dimension(1))
    val bytes = image.render(full, scaled, Image.Format.Png, budget).toOption.get
    val actual = Png.decode(bytes.toVector, Raster.Budget(3)).toOption.get.pixels.map(Raster.Pixel.int)
    assertEquals(actual.head, 0xffff0000)
    assertEquals(actual.last, 0xff0000ff)
    assert(Set(127, 128).contains((actual(1) >>> 16) & 255))
    assert(Set(127, 128).contains(actual(1) & 255))
    val cropped = full.modify(_.x).setTo(Image.Coordinate(1)).modify(_.width).setTo(Image.Dimension(1))
    val clipped = image.render(cropped, scaled, Image.Format.Png, budget).toOption.get
    assert(
      Png
        .decode(clipped.toVector, Raster.Budget(3))
        .toOption
        .get
        .pixels
        .forall(pixel => Raster.Pixel.int(pixel) == 0xff0000ff)
    )

  test("refuse empty, corrupt and truncated input as values"):
    assertEquals(Image.decode(ArraySeq.empty, budget).left.toOption, Some(Image.Problem.Corrupt))
    assert(Image.decode(ArraySeq[Byte](1, 2, 3), budget).isLeft)
    assert(Image.decode(fixture.take(40), budget).isLeft)

  test("enforce input bytes and dimensions before decoding pixels"):
    assertEquals(
      Image.decode(fixture, budget.modify(_.inputBytes).setTo(Image.ByteBudget(1))).left.toOption,
      Some(Image.Problem.Budget)
    )
    assertEquals(
      Image.decode(fixture, budget.modify(_.inputPixels).setTo(Image.PixelBudget(1L))).left.toOption,
      Some(Image.Problem.Budget)
    )

  test("refuse outside and invalid regions and output pixel and streaming byte overflow"):
    val image = Image.decode(fixture, budget).toOption.get
    assertEquals(
      image.render(crop.modify(_.x).setTo(Image.Coordinate(4)), extent, Image.Format.Png, budget),
      Left(Image.Problem.Region)
    )
    assertEquals(
      image.render(crop.modify(_.x).setTo(Image.Coordinate(-1)), extent, Image.Format.Png, budget),
      Left(Image.Problem.Region)
    )
    assertEquals(
      image.render(crop, extent, Image.Format.Png, budget.modify(_.outputPixels).setTo(Image.PixelBudget(1L))),
      Left(Image.Problem.Budget)
    )
    Vector(Image.Format.Png, Image.Format.Jpeg).foreach { format =>
      assertEquals(
        image.render(crop, extent, format, budget.modify(_.outputBytes).setTo(Image.ByteBudget(16))),
        Left(Image.Problem.Budget)
      )
    }
