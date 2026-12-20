package com.histmersion
package web.explore

import web.kernel.map.{JsValue, Position}

import com.raquo.laminar.api.L.*
import munit.FunSuite
import org.scalajs.dom.{document, HTMLElement}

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
    val point = MapPoints(
      PointLayers.Kind.Pictures,
      Position.degrees(latitude = 40, longitude = 20),
      properties.updated("label", JsValue.Text("<img onerror=bad>"))
    )
    val activated = Var(Option.empty[MapPoints])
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
