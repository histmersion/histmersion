package com.histmersion
package web.explore

import api.media.assets.Asset
import api.media.pictures.Picture
import kernel.Newtype
import web.kernel.map.{JsValue, Position}

import com.raquo.laminar.api.L.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import org.scalajs.dom.{document, HTMLElement}

import java.util.UUID

final class MediaPopupSuite extends FunSuite:
  private val properties = JsValue.record(
    "uid" -> JsValue.Text("fixture/one"),
    "citekey" -> JsValue.Text("source & 海"),
    "assetName" -> JsValue.Text("figure 1.jpg"),
    "credit" -> JsValue.Text("Museum"),
    "author" -> JsValue.Text("Artist"),
    "license" -> JsValue.Text("CC BY"),
    "provider" -> JsValue.Text("Collection")
  )

  test("thumbnail and original URLs come from their operation, encoding reserved path characters"):
    assertEquals(MediaPopup.thumbnail(properties), Some("/media/fixture%2Fone/thumb"))
    assertEquals(MediaPopup.full(properties.updated("citekey", JsValue.Absent)), Some("/media/fixture%2Fone/file"))

  test("source figures use the IIIF image operation with encoded source and file name"):
    assertEquals(
      MediaPopup.full(properties),
      Some("/iiif/source%20%26%20%E6%B5%B7/figure%201.jpg/full/max/0/default.jpg")
    )

  test("credits include author, credit, license and provider once"):
    assertEquals(MediaPopup.credit(properties), "Artist · Museum · CC BY · Collection")
    assertEquals(MediaPopup.credit(properties.updated("author", JsValue.Text("Museum"))), "Museum · CC BY · Collection")

  test("image and source targets reject executable and foreign-origin image addresses"):
    Vector("javascript:alert(1)", "data:image/svg+xml,bad", "//elsewhere/image", "https://elsewhere/image").foreach(
      address => assertEquals(MediaPopup.local(address), None)
    )
    assertEquals(MediaPopup.link("javascript:alert(1)"), None)
    assertEquals(MediaPopup.link("https://example.org/source"), Some("https://example.org/source"))

  test("popup text is escaped and activation uses the data already on the point"):
    val container = document.createElement("div")
    val _ = document.body.appendChild(container)
    val point = Pictured.of(
      MapPoints(
        PointLayers.Kind.Pictures,
        Position.degrees(latitude = 40, longitude = 20),
        properties.updated("label", JsValue.Text("<img onerror=bad>"))
      )
    )
    val activated = Var(Option.empty[Pictured])
    val root = render(container, MediaPopup.element(point, _ => (), value => activated.set(Some(value))))
    try
      assert(container.textContent.contains("<img onerror=bad>"))
      assertEquals(container.querySelectorAll("script").length, 0)
      val buttons = container.querySelectorAll("button")
      Vector
        .tabulate(buttons.length)(buttons(_))
        .collectFirst { case button: HTMLElement if button.textContent == "Open full size" => button }
        .getOrElse(fail("missing open button"))
        .click()
      assertEquals(activated.now(), Some(point))
    finally
      val _ = root.unmount()
      val _ = document.body.removeChild(container)

  test("a picture from the results list opens the same popup as its marker: caption, kind, thumbnail and credit"):
    val uid = Asset.Uid.lift.rewrapped(MediaPopupSuite.Ident.of("00000000-0000-0000-0000-000000000001"))
    def listedWith(caption: Option[Asset.Caption], kind: Option[Asset.Kind]) = Picture(
      uid = uid,
      revision = Asset.Revision(1L),
      name = Asset.Name("lion-gate.jpg"),
      mime = Asset.Mime("image/jpeg"),
      bytes = Asset.ByteCount(10L),
      citekey = Some(Asset.Source("wace1949")),
      provider = Some(Picture.Provider("fixture")),
      providerKey = None,
      width = None,
      height = None,
      kind = kind,
      caption = caption,
      license = Some(Asset.License("CC BY")),
      licenseUrl = None,
      author = None,
      credit = Some(Picture.Credit("Museum")),
      sourceUrl = None,
      originalUrl = None,
      retrievedAt = None,
      thumbUrl = None,
      fileUrl = Picture.Url.file(uid),
      targets = Vector.empty
    )
    val shown = Pictured.of(listedWith(Some(Asset.Caption("The Lion Gate")), Some(Asset.Kind.Photo)))
    assertEquals((shown.title, shown.note), ("The Lion Gate", "photo"))
    assertEquals(MediaPopup.thumbnail(shown.properties), Some("/media/00000000-0000-0000-0000-000000000001/thumb"))
    assertEquals(MediaPopup.credit(shown.properties), "Museum · CC BY · fixture")
    val bare = Pictured.of(listedWith(None, None))
    assertEquals((bare.title, bare.note), ("lion-gate.jpg", "picture"))

object MediaPopupSuite:
  object Ident extends Newtype[UUID, Pure]:
    def of(text: String): T = carry(UUID.fromString(text))
