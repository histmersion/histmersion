package com.histmersion
package web.explore

import api.kernel.operation.Permission
import api.kernel.problem.Problem
import api.kernel.style.Class
import api.library.Citekey
import api.media.assets.{Asset, Iiif, IiifOperations}
import api.media.pictures.{Picture, PictureOperations}
import kernel.boundary.dom.DomValue
import web.kernel.entitlement.Allowed
import web.kernel.map.JsValue
import web.kernel.markup.Classes
import web.kernel.request.{Encoding, Fetcher, Loaded, Request}

import com.raquo.laminar.api.L.*
import org.scalajs.dom.{document, window, HTMLElement, URL}

import scala.scalajs.js.JavaScriptException

object MediaPopup:
  private def parsed(address: String): Option[URL] =
    try Some(new URL(address, window.location.href))
    catch case _: JavaScriptException => None

  def local(address: String): Option[String] =
    parsed(address)
      .filter(url => url.origin == window.location.origin && Set("http:", "https:").contains(url.protocol))
      .map(url => url.pathname + url.search)

  def link(address: String): Option[String] =
    parsed(address).filter(url => Set("http:", "https:").contains(url.protocol)).map(_.href)

  private def read[T](properties: JsValue, name: String)(using dom: DomValue[T]): Option[T] =
    properties.field(name).asText.flatMap(text => dom.read(text).toOption)

  def named(properties: JsValue): Option[(Asset.Source, Asset.Name)] =
    read[Asset.Source](properties, "citekey").zip(read[Asset.Name](properties, "assetName"))

  def thumbnail(properties: JsValue): Option[String] =
    read[Picture.Reference](properties, "uid")
      .flatMap(reference =>
        Encoding.call(PictureOperations.operation(PictureOperations.Thumbnail), reference).map(_.path)
      )
      .orElse(properties.field("thumbUrl").asText.flatMap(local))

  def full(properties: JsValue): Option[String] =
    named(properties)
      .flatMap { named =>
        Encoding
          .call(
            IiifOperations.operation(IiifOperations.Image),
            (named, ((Iiif.Text("full"), Iiif.Text("max")), (Iiif.Text("0"), Iiif.Text("default.jpg"))))
          )
          .map(_.path)
      }
      .orElse(
        read[Picture.Reference](properties, "uid").flatMap(reference =>
          Encoding.call(PictureOperations.operation(PictureOperations.File), reference).map(_.path)
        )
      )
      .orElse(properties.field("fileUrl").asText.flatMap(local))

  def credit(properties: JsValue): String =
    Vector("author", "credit", "license", "provider")
      .flatMap(name => properties.field(name).asText)
      .distinct
      .mkString(" · ")

  def element(point: MapPoints, open: Citekey => Unit, enlarge: MapPoints => Unit): HtmlElement =
    val properties = point.properties
    div(
      h3(point.title),
      p(point.note),
      thumbnail(properties).fold(emptyNode)(address =>
        img(Classes.of(Class.MediaThumb), src := address, alt := point.title)
      ),
      p(credit(properties)),
      properties
        .field("sourceUrl")
        .asText
        .flatMap(link)
        .fold(emptyNode)(address =>
          a(href := address, target := "_blank", rel := "noopener noreferrer", "View at source ↗")
        ),
      properties
        .field("licenseUrl")
        .asText
        .flatMap(link)
        .fold(emptyNode)(address => a(href := address, target := "_blank", rel := "noopener noreferrer", "License ↗")),
      div(
        Classes.of(Class.Toolbar),
        div(
          Classes.of(Class.BtnGroup),
          full(properties).fold(emptyNode)(_ =>
            button(Classes.of(Class.Btn), typ := "button", "Open full size", onClick --> (_ => enlarge(point)))
          ),
          read[Citekey](properties, "citekey").fold(emptyNode)(citekey =>
            button(Classes.of(Class.Btn), typ := "button", "Source", onClick --> (_ => open(citekey)))
          )
        )
      )
    )

  def lightbox(point: MapPoints, transport: Fetcher, close: () => Unit)(using
      Allowed[Permission.MediaRead]
  ): HtmlElement =
    val info = Request.of(IiifOperations, IiifOperations.Info, transport)
    div(
      Classes.of(Class.Lightbox),
      role := "dialog",
      aria.label := point.title,
      onKeyDown.filter(_.key == "Escape").stopPropagation.preventDefault --> (_ => close()),
      inContext { box =>
        onKeyDown.filter(_.key == "Tab").preventDefault --> { event =>
          val nodes = box.ref.querySelectorAll("button, a[href]")
          val focusable = Vector.tabulate(nodes.length)(nodes(_)).collect { case element: HTMLElement => element }
          val index = focusable.indexWhere(_ eq document.activeElement)
          val next =
            if event.shiftKey then (index - 1 + focusable.size) % focusable.size else (index + 1) % focusable.size
          focusable.lift(next).foreach(_.focus())
        }
      },
      button(
        Classes.of(Class.Btn),
        typ := "button",
        "Close figure",
        onClick --> (_ => close()),
        onMountUnmountCallbackWithState(
          mount = context =>
            val previous = document.activeElement match
              case element: HTMLElement => Some(element)
              case _                    => None
            context.thisNode.ref.focus()
            previous
          ,
          unmount = (_, previous) => previous.flatten.filter(_.isConnected).foreach(_.focus())
        )
      ),
      figure(
        full(point.properties).fold(emptyNode)(address => img(src := address, alt := point.title)),
        figCaption(
          h3(point.title),
          p(point.note),
          p(credit(point.properties)),
          child.text <-- info.state.map {
            case Loaded.Ready(value) =>
              s"IIIF · ${summon[DomValue[Iiif.Dimension]].write(value.width)} × ${summon[DomValue[Iiif.Dimension]].write(value.height)}"
            case Loaded.Failed(error)            => summon[DomValue[Problem.Text]].write(error.problems.head.text)
            case Loaded.Unreachable(_)           => "The server does not answer."
            case Loaded.Garbled                  => "The IIIF information could not be read."
            case Loaded.Idle | Loaded.Loading(_) => ""
          }
        )
      ),
      onMountCallback(_ => named(point.properties).foreach(info.run))
    )
