package com.histmersion
package kernel.boundary.raster

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class ImageSuite extends FunSuite:
  private val budget = Image.Budget(
    inputBytes = Image.ByteBudget(65536),
    inputPixels = Image.PixelBudget(4096L),
    outputPixels = Image.PixelBudget(4096L),
    outputBytes = Image.ByteBudget(65536)
  )
  private val crop = Image.Crop(Image.Coordinate(0), Image.Coordinate(0), Image.Dimension(4), Image.Dimension(3))
  private val extent = Image.Extent(Image.Dimension(4), Image.Dimension(3))
  private def fixture: Vector[Byte] =
    val pixels = Vector.tabulate(12)(n => Raster.Pixel.argb(if n % 2 == 0 then 0x0080ff20 else 0xff205080))
    val raster = Raster.from(width = 4, height = 3, pixels = pixels, budget = Raster.Budget(12)).toOption.get
    Png.encode(raster, Png.Compression(1))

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
    assertEquals(bytes.take(2), Vector(0xff.toByte, 0xd8.toByte))
    val png = image.render(crop, extent, Image.Format.Png, budget).toOption.get
    val raster = Png.decode(png, Raster.Budget(12)).toOption.get
    assertEquals(Raster.Pixel.int(raster.pixels.head) >>> 24, 0)
    assertEquals(Raster.Pixel.int(raster.pixels(1)) >>> 24, 255)
    val transparent = Raster
      .from(width = 4, height = 3, pixels = Vector.fill(12)(Raster.Pixel.argb(0)), budget = Raster.Budget(12))
      .toOption
      .get
    val clear = Image.decode(Png.encode(transparent, Png.Compression(1)), budget).toOption.get
    val jpeg = clear.render(crop, extent, Image.Format.Jpeg, budget).toOption.get
    val decoded = Image.decode(jpeg, budget).toOption.get.render(crop, extent, Image.Format.Png, budget).toOption.get
    val white = Png.decode(decoded, Raster.Budget(12)).toOption.get
    assert(white.pixels.forall(pixel => Raster.Pixel.int(pixel) == 0xffffffff))

  test("bilinear interpolation mixes the midpoint and cropped pixels use their local origin"):
    val pixels = Vector(Raster.Pixel.argb(0xffff0000), Raster.Pixel.argb(0xff0000ff))
    val source = Raster.from(width = 2, height = 1, pixels = pixels, budget = Raster.Budget(2)).toOption.get
    val image = Image.decode(Png.encode(source, Png.Compression(1)), budget).toOption.get
    val full = Image.Crop(Image.Coordinate(0), Image.Coordinate(0), Image.Dimension(2), Image.Dimension(1))
    val scaled = Image.Extent(Image.Dimension(3), Image.Dimension(1))
    val bytes = image.render(full, scaled, Image.Format.Png, budget).toOption.get
    val actual = Png.decode(bytes, Raster.Budget(3)).toOption.get.pixels.map(Raster.Pixel.int)
    assertEquals(actual.head, 0xffff0000)
    assertEquals(actual.last, 0xff0000ff)
    assert(Set(127, 128).contains((actual(1) >>> 16) & 255))
    assert(Set(127, 128).contains(actual(1) & 255))
    val cropped = full.modify(_.x).setTo(Image.Coordinate(1)).modify(_.width).setTo(Image.Dimension(1))
    val clipped = image.render(cropped, scaled, Image.Format.Png, budget).toOption.get
    assert(
      Png.decode(clipped, Raster.Budget(3)).toOption.get.pixels.forall(pixel => Raster.Pixel.int(pixel) == 0xff0000ff)
    )

  test("refuse empty, corrupt and truncated input as values"):
    assertEquals(Image.decode(Vector.empty, budget).left.toOption, Some(Image.Problem.Corrupt))
    assert(Image.decode(Vector[Byte](1, 2, 3), budget).isLeft)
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
