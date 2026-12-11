package com.histmersion
package kernel.boundary.raster

import munit.FunSuite

import java.nio.{ByteBuffer, ByteOrder}

import scala.util.Random

final class WebpSuite extends FunSuite:
  private val budget = Raster.Budget(65536)

  private def resource(name: String): Vector[Byte] =
    val input = Option(getClass.getResourceAsStream(s"/webp/$name")).getOrElse(fail(name))
    try input.readAllBytes().toVector
    finally input.close()

  private def check(webp: String, png: String): Unit =
    val expected = Png.decode(resource(png), budget).getOrElse(fail("PNG reference"))
    val actual = Webp.decode(resource(webp), budget).getOrElse(fail("WebP decode"))
    assertEquals(Raster.Width.int(actual.width), Raster.Width.int(expected.width))
    assertEquals(Raster.Height.int(actual.height), Raster.Height.int(expected.height))
    assertEquals(actual.pixels.map(Raster.Pixel.int), expected.pixels.map(Raster.Pixel.int))

  Vector("solid", "palette2", "palette4", "palette16", "palette32", "gradient", "alpha", "repeated", "regions")
    .foreach { name =>
      Vector(0, 6).foreach { method =>
        test(s"lossless $name at method $method matches the independent PNG reference"):
          check(webp = s"$name-m$method.webp", png = s"$name.png")
      }
    }

  (0 until 14).foreach { mode =>
    test(s"predictor mode $mode agrees with the independent decoder on borders and overflow"):
      check(webp = s"predictor$mode.webp", png = s"predictor$mode.png")
  }

  test("signed colour coefficients recover all channels"):
    check(webp = "signed-colour.webp", png = "signed-colour.png")

  Vector("entropy-groups", "colour-cache", "overlapping-reference").foreach { name =>
    test(s"$name agrees with the independent decoder"):
      check(webp = s"$name.webp", png = s"$name.png")
  }

  private def extended(flags: Int, width: Int, height: Int): Vector[Byte] =
    val original = resource("predictor0.webp")
    val payload = Vector(flags.toByte, 0.toByte, 0.toByte, 0.toByte) ++
      Vector.tabulate(3)(index => ((width - 1) >>> (8 * index)).toByte) ++
      Vector.tabulate(3)(index => ((height - 1) >>> (8 * index)).toByte)
    val extension = Vector[Byte](86, 80, 56, 88, 10, 0, 0, 0) ++ payload
    val size =
      ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(original.size + extension.size - 8).array().toVector
    original.take(4) ++ size ++ original.slice(8, 12) ++ extension ++ original.drop(12)

  test("extended still images retain the lossless pixel values"):
    val original = Webp.decode(resource("predictor0.webp"), budget)
    val expanded = Webp.decode(extended(flags = 16, width = 9, height = 9), budget)
    assertEquals(expanded.map(_.pixels.map(Raster.Pixel.int)), original.map(_.pixels.map(Raster.Pixel.int)))

  test("the extended canvas must match the lossless image dimensions"):
    assertEquals(Webp.decode(extended(flags = 16, width = 10, height = 9), budget), Left(Raster.Problem.Dimensions))

  test("animated images are refused"):
    assertEquals(Webp.decode(extended(flags = 18, width = 9, height = 9), budget), Left(Raster.Problem.Unsupported))

  test("dimensions are checked before entropy allocation"):
    assertEquals(Webp.decode(resource("gradient-m6.webp"), Raster.Budget(1)), Left(Raster.Problem.BudgetExceeded))

  test("RIFF framing refuses truncated or trailing bytes"):
    val bytes = resource("solid-m6.webp")
    (0 until bytes.size).foreach { length =>
      assert(Webp.decode(bytes.take(length), budget).isLeft)
    }
    assertEquals(Webp.decode(bytes :+ 0.toByte, budget), Left(Raster.Problem.Trailing))

  test("an unsupported lossless version is a format problem"):
    val bytes = resource("solid-m6.webp")
    val changed = bytes.updated(24, (bytes(24).toInt | 0x20).toByte)
    assertEquals(Webp.decode(changed, budget), Left(Raster.Problem.Unsupported))

  test("entropy truncation is a format problem after correcting container lengths"):
    val bytes = resource("gradient-m6.webp")
    val cut = bytes.take(26)
    val riff = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(cut.size - 8).array().toVector
    val chunk = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(cut.size - 20).array().toVector
    val changed = cut.take(4) ++ riff ++ cut.slice(8, 16) ++ chunk ++ cut.drop(20)
    assert(Webp.decode(changed, budget).isLeft)

  test("bounded damaged streams return format values"):
    val original = resource("gradient-m6.webp")
    val random = new Random(9174L)
    (0 until 200).foreach { _ =>
      val at = random.nextInt(original.size)
      val changed = original.updated(at, (original(at).toInt ^ (1 << random.nextInt(8))).toByte)
      val _ = Webp.decode(changed, budget)
    }
