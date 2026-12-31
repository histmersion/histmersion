package com.histmersion
package web.explore

import api.media.assets.Asset
import api.media.pictures.Picture
import kernel.boundary.dom.DomValue
import web.kernel.map.JsValue

import java.util.Locale

final case class Pictured(title: String, note: String, properties: JsValue) derives CanEqual

object Pictured:
  def of(point: MapPoints): Pictured = Pictured(title = point.title, note = point.note, properties = point.properties)

  private def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)
  private def text[T](value: T)(using dom: DomValue[T]): JsValue = JsValue.Text(dom.write(value))
  private def optional[T](value: Option[T])(using dom: DomValue[T]): JsValue = value.fold(JsValue.Absent)(text)

  def of(picture: Picture): Pictured =
    val kind = picture.kind.map(_.toString.toLowerCase(Locale.ROOT))
    Pictured(
      title = picture.caption.fold(written(picture.name))(caption => written[Asset.Caption](caption)),
      note = kind.getOrElse("picture"),
      properties = JsValue.record(
        "uid" -> text(picture.uid),
        "label" -> text(picture.name),
        "assetName" -> text(picture.name),
        "citekey" -> optional(picture.citekey),
        "kind" -> kind.fold(JsValue.Absent)(JsValue.Text(_)),
        "caption" -> optional(picture.caption),
        "provider" -> optional(picture.provider),
        "license" -> optional(picture.license),
        "credit" -> optional(picture.credit),
        "thumbUrl" -> optional(picture.thumbUrl),
        "fileUrl" -> text(picture.fileUrl),
        "sourceUrl" -> optional(picture.sourceUrl),
        "licenseUrl" -> optional(picture.licenseUrl),
        "author" -> optional(picture.author)
      )
    )
