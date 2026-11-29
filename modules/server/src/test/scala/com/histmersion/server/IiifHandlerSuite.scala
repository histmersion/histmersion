package com.histmersion
package server
import com.histmersion.api.json.NewtypeCodecs.given
import com.histmersion.util.json.RawJson.*

import com.histmersion.testsupport.ComparedByValue.given

import com.histmersion.config.*
import com.histmersion.domain.*

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import com.histmersion.api.media.Iiif
import com.histmersion.api.library.ArchiveFile
import com.histmersion.api.media.ImageSize

class IiifHandlerSuite extends munit.FunSuite:

  private def testPng(w: Int = 100, h: Int = 80): Array[Byte] =
    val img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
    val g = img.createGraphics()
    g.setColor(java.awt.Color.RED)
    g.fillRect(0, 0, w, h)
    g.dispose()
    val out = new ByteArrayOutputStream()
    ImageIO.write(img, "PNG", out)
    out.toByteArray

  test("parseFilename: default.jpg"):
    assertEquals(Iiif.parseFormat(ArchiveFile.Format.Wire("jpg")), Right("jpg"))
    assertEquals(Iiif.parseFormat(ArchiveFile.Format.Wire("png")), Right("png"))

  test("parseFilename: rejects non-default quality"):
    assert(Iiif.parseFormat(ArchiveFile.Format.Wire("tiff")).isLeft)

  test("Region: case insensitive"):
    assertEquals(Iiif.Region.parse(Iiif.Region.Wire("FULL")), Right(Iiif.Region.Full))
    assertEquals(Iiif.Region.parse(Iiif.Region.Wire("Full")), Right(Iiif.Region.Full))

  test("Region: whitespace tolerance"):
    assertEquals(Iiif.Region.parse(Iiif.Region.Wire(" full ")), Right(Iiif.Region.Full))

  test("Size: best fit with equal dimensions"):
    assertEquals(
      Iiif.Size.parse(Iiif.Size.Wire("!100,100")),
      Right(Iiif.Size.BestFit(Iiif.Size.BestFit.W(100), Iiif.Size.BestFit.H(100)))
    )

  test("Size: single dimension w"):
    assertEquals(Iiif.Size.parse(Iiif.Size.Wire("50,")), Right(Iiif.Size.Width(Iiif.Size.Width.W(50))))

  test("Size: single dimension h"):
    assertEquals(Iiif.Size.parse(Iiif.Size.Wire(",75")), Right(Iiif.Size.Height(Iiif.Size.Height.H(75))))

  test("infoJson includes IIIF required fields"):
    val json = Iiif.infoJson(
      Iiif.ImageId("http://localhost:8000/iiif/test2024/fig1.png"),
      ImageSize.Width(1024),
      ImageSize.Height(768)
    )
    val c = json.cursor
    assert(c.get[String]("@context").isRight)
    assert(c.get[String]("type").isRight)
    assert(c.get[String]("protocol").isRight)
    assert(c.get[Int]("width").contains(1024))
    assert(c.get[Int]("height").contains(768))
    assert(c.get[String]("profile").contains("level1"))

  test("infoJson extraFeatures lists Level 1 features"):
    val json = Iiif.infoJson(Iiif.ImageId("http://x/iiif/a/b"), ImageSize.Width(100), ImageSize.Height(100))
    val features = json.cursor.downField("extraFeatures").as[List[String]]
    assert(features.isRight)
    assert(features.toOption.get.contains("regionByPx"))
    assert(features.toOption.get.contains("sizeByW"))
    assert(features.toOption.get.contains("sizeByH"))
    assert(features.toOption.get.contains("sizeByWh"))
    assert(features.toOption.get.contains("sizeByForcedWh"))
