package com.histmersion
package web.library

import api.kernel.Html
import api.kernel.operation.{Command, Permission}
import api.kernel.style.Class
import api.library.Citekey
import api.research.articles.Slug
import web.explore.Filter
import web.kernel.entitlement.Entitlements
import web.kernel.markup.{Classes, HtmlSink}
import web.kernel.request.{Call, Fetcher}
import web.widgets.Icon
import web.windows.WindowKey

import com.raquo.laminar.api.L.*
import org.scalajs.dom.{Element, EventTarget, MouseEvent}

import scala.scalajs.js.URIUtils

final class PageWindow(
    transport: Fetcher,
    personal: MyLibrary^,
    named: (WindowKey, WindowKey.Caption) => Unit,
    changed: EventStream[Citekey] = EventStream.empty
):
  def source(citekey: Citekey, held: Entitlements): HtmlElement =
    window(
      WindowKey.Source(citekey),
      div(
        Classes.of(Class.WmActions),
        button(
          typ := "button",
          Classes.of(Class.Btn, Class.BtnGhost, Class.BtnSm),
          title := "Citation graph",
          Icon.Graph.element,
          span("Graph"),
          onClick --> (_ => personal.pin(WindowKey.Graph(citekey)))
        ),
        held
          .allowed[Permission.LibraryWrite]
          .fold(emptyNode)(_ =>
            button(
              typ := "button",
              Classes.of(Class.Btn, Class.BtnGhost, Class.BtnSm),
              title := "Edit this source's metadata",
              Icon.Edit.element,
              span("Edit"),
              onClick --> (_ => personal.pin(WindowKey.EditSource(citekey)))
            )
          )
      )
    )

  def article(slug: Slug): HtmlElement = window(WindowKey.Article(slug), emptyNode)

  private def window(key: WindowKey, actions: Modifier[HtmlElement]): HtmlElement =
    val asked: Var[PageWindow.Query] = Var(Vector.empty)
    val again: EventBus[Unit] = new EventBus[Unit]
    val markup: Var[Option[Html]] = Var(None)
    val failed: Var[Option[String]] = Var(None)
    div(
      Classes.of(Class.PageWindow),
      actions,
      changed.filter(citekey => key == WindowKey.Source(citekey)) --> (_ => again.emit(())),
      EventStream
        .merge(EventStream.fromValue(()), asked.signal.changes.mapToUnit, again.events)
        .flatMapSwitch(_ => PageWindow.call(key, asked.now()).fold(EventStream.empty)(transport.send)) --> {
        case Fetcher.Answer.Answered(status, text) if status / 100 == 2 =>
          failed.set(None)
          markup.set(Some(Html.sanitised(text)))
        case Fetcher.Answer.Answered(status, _) => failed.set(Some(s"The page could not be read (HTTP $status)."))
        case Fetcher.Answer.Unreachable         => failed.set(Some("The server could not be reached."))
      },
      child.maybe <-- failed.signal.map(_.map(text => p(Classes.of(Class.Status, Class.StatusFailed), text))),
      child.maybe <-- markup.signal
        .combineWith(failed.signal)
        .map((shown, error) => Option.when(shown.isEmpty && error.isEmpty)(p(Classes.of(Class.Muted), "Loading…"))),
      div(
        Classes.of(Class.WmPage),
        HtmlSink(markup.signal.map(_.getOrElse(Html.empty))).bound,
        inContext(element =>
          markup.signal.changes.filter(_.isDefined) --> { _ =>
            Option(element.ref.querySelector("h1, h2"))
              .flatMap(heading => MyLibrary.present[WindowKey.Caption](heading.textContent))
              .foreach(caption => named(key, caption))
          }
        ),
        onClick --> { event =>
          PageWindow.link(event).flatMap(PageWindow.followed).foreach { followed =>
            event.preventDefault()
            followed match
              case PageWindow.Link.Anchor(id)                           => PageWindow.scrollTo(event.currentTarget, id)
              case PageWindow.Link.Refine(chip)                         => personal.refine(chip)
              case PageWindow.Link.Open(target, query) if target == key => asked.set(query)
              case PageWindow.Link.Open(target, _)                      => personal.pin(target)
          }
        }
      )
    )

object PageWindow:
  type Query = Vector[(String, String)]

  enum Link derives CanEqual:
    case Anchor(id: String)
    case Refine(chip: Filter.Chip)
    case Open(key: WindowKey, query: Query)

  def call(key: WindowKey, query: Query): Option[Call] = key match
    case WindowKey.Source(citekey) => Some(page(Vector("source", LibraryPage.written(citekey)), query))
    case WindowKey.Article(slug)   => Some(page(Vector("article", LibraryPage.written(slug)), query))
    case WindowKey.Graph(_) | WindowKey.EditSource(_) | WindowKey.Upload | WindowKey.UploadFor(_) | WindowKey.Merge |
        WindowKey.Jobs | WindowKey.Acquire | WindowKey.Tasks | WindowKey.Log | WindowKey.ApiKey | WindowKey.About |
        WindowKey.Runs | WindowKey.Models | WindowKey.Approvals | WindowKey.Goals | WindowKey.GoalBoard |
        WindowKey.GoalPage(_) | WindowKey.Managers | WindowKey.Run(_) | WindowKey.Manager(_) =>
      None

  def page(segments: Vector[String], query: Query): Call =
    Call(
      method = Command.Method.Get,
      segments = segments,
      query = query.filter((name, _) => name != "fragment") :+ ("fragment" -> "true"),
      body = None
    )

  def followed(href: String): Option[Link] =
    inPage(href).map(Link.Anchor(_)).orElse(refined(href).map(Link.Refine(_))).orElse(opened(href))

  def inPage(href: String): Option[String] = Option.when(href.startsWith("#") && href.length > 1)(href.drop(1))

  def refined(href: String): Option[Filter.Chip] =
    """^/?#([A-Za-z]+)=(.+)$""".r
      .findFirstMatchIn(href.trim)
      .flatMap(found => Option(found.group(1)).zip(Option(found.group(2))))
      .flatMap((key, value) => Filter.Chip.Field.keyed(key).flatMap(_.chip(URIUtils.decodeURIComponent(value))))

  def opened(href: String): Option[Link] =
    """^/(source|article)/([^/?#]+)(?:\?([^#]*))?""".r
      .findFirstMatchIn(href)
      .flatMap(found =>
        Option(found.group(1)).zip(Option(found.group(2))).map((kind, id) => (kind, id, Option(found.group(3))))
      )
      .flatMap { (kind, id, query) =>
        val decoded = URIUtils.decodeURIComponent(id)
        val key = kind match
          case "source" => MyLibrary.present[Citekey](decoded).map(WindowKey.Source(_))
          case _        => MyLibrary.present[Slug](decoded).map(WindowKey.Article(_))
        key.map(Link.Open(_, query.fold(Vector.empty)(parameters)))
      }

  def parameters(query: String): Query =
    query
      .split('&')
      .toVector
      .filter(_.nonEmpty)
      .map(pair =>
        pair.split("=", 2) match
          case Array(name, value) => (URIUtils.decodeURIComponent(name), URIUtils.decodeURIComponent(value))
          case _                  => (URIUtils.decodeURIComponent(pair), "")
      )

  private def link(event: MouseEvent): Option[String] =
    if !LibraryLists.plain(event) then None
    else
      event.target match
        case target: Element => Option(target.closest("a")).flatMap(anchor => Option(anchor.getAttribute("href")))
        case _               => None

  private def scrollTo(root: EventTarget, id: String): Unit = root match
    case element: Element =>
      Option(element.querySelector(s"""[id="${id.replace("\"", "")}"]""")).foreach(_.scrollIntoView())
    case _ => ()
