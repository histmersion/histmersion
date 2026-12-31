package com.histmersion
package web.shell

import api.catalogue.events.{Event as CatalogueEvent, EventsOperations}
import api.catalogue.places.{Place as CataloguePlace, PlacesOperations}
import api.kernel.operation.Permission
import api.kernel.style.{Class, Token}
import api.kernel.time.Year
import api.library.{Citekey, LibraryOperations}
import api.library.sources.Source as LibrarySource
import api.research.articles.{Article as ResearchArticle, ArticleOperations, Slug}
import api.settings.instance.UiConfig
import kernel.boundary.dom.DomValue
import kernel.boundary.dom.DomValue.writeProperty
import web.explore.Delay
import web.explore.Delay.settled
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.windows.Px

import com.raquo.airstream.ownership.ManualOwner
import com.raquo.laminar.api.L.*
import org.scalajs.dom.{Element, Event as DomEvent, HTMLElement}

import scala.scalajs.js.JavaScriptException
import scala.scalajs.js.URIUtils.{decodeURIComponent, encodeURIComponent}

final class Preview(transport: Fetcher, settings: UiConfig, pause: Preview.Pause):
  private val wanted: Var[Option[Preview.Anchored]] = Var(None)
  private val pinned: Var[Boolean] = Var(false)
  private val overCard: Var[Boolean] = Var(false)
  private val leaving: Var[Boolean] = Var(false)
  private val cache: Var[Preview.Cache] = Var(Preview.Cache.empty(Preview.capacity(settings)))

  def element(held: Entitlements): HtmlElement =
    val shown: Signal[Option[(Preview.Anchored, Preview.Card)]] = wanted.signal
      .combineWith(cache.signal)
      .map((anchored, kept) => anchored.flatMap(at => kept.get(at.item).map(card => (at, card))))
    div(
      Classes.of(Class.PreviewCard),
      Classes.when(shown.map(_.isEmpty), Class.IsHidden),
      Classes.when(pinned.signal, Class.IsPinned),
      role := "dialog",
      aria.label := "Preview",
      inContext(card =>
        Seq(
          shown --> (_.foreach((at, _) => Preview.place(card.ref, at))),
          documentEvents(_.onMouseOver).filter(event => !Preview.within(card.ref, event)).map(Preview.anchored) -->
            (found => if !pinned.now() then hover(found)),
          documentEvents(_.onFocus.useCapture)
            .filter(event => !Preview.within(card.ref, event))
            .map(Preview.anchored) -->
            (found => if !pinned.now() then hover(found)),
          documentEvents(_.onKeyDown).filter(_.key == "Escape") --> (_ => dismiss())
        )
      ),
      pause.settle(wanted.signal.changes.collect { case Some(at) => at.item }, settings) --> (item =>
        if !cache.now().holds(item) then load(item, held)
      ),
      pause.settle(leaving.signal.changes.filter(identity), settings) --> (_ => left()),
      onMouseEnter --> (_ => overCard.set(true)),
      onMouseLeave --> { _ =>
        overCard.set(false)
        leaving.set(true)
      },
      onClick --> (_ => pinned.set(true)),
      button(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnIcon, Class.PreviewClose),
        aria.label := "Close the preview",
        "×",
        onClick.stopPropagation --> (_ => dismiss())
      ),
      div(Classes.of(Class.PreviewTitle), child.text <-- shown.map(_.fold("")(_._2.title))),
      children <-- shown.map(
        _.fold(Vector.empty[HtmlElement])(_._2.lines.map(line => p(Classes.of(Class.Muted), line)))
      ),
      child <-- shown.map(_.flatMap(_._2.text).fold(emptyNode)(text => p(Classes.of(Class.PreviewText), text)))
    )

  def closing[A](moves: EventStream[A]): Modifier[HtmlElement] = moves --> (_ => dismiss())

  private def dismiss(): Unit =
    pinned.set(false)
    wanted.set(None)

  private def hover(found: Option[Preview.Anchored]): Unit = found match
    case Some(at) =>
      leaving.set(false)
      wanted.set(Some(at))
    case None => if wanted.now().isDefined then leaving.set(true)

  private def left(): Unit = if leaving.now() && !overCard.now() && !pinned.now() then wanted.set(None)

  private def kept(item: Preview.Item)(card: Preview.Card): Unit = cache.update(_.put(item, card))

  private def load(item: Preview.Item, held: Entitlements): Unit = Preview.fetch(transport, item, held)(kept(item))

object Preview:
  def fetch(transport: Fetcher, item: Item, held: Entitlements)(answered: Card => Unit): Unit = item match
    case Item.Source(citekey) =>
      held.allowed[Permission.LibraryRead].foreach { allowed =>
        given Allowed[Permission.LibraryRead] = allowed
        val request = Request.of(LibraryOperations, LibraryOperations.ShowSource, transport)
        once(request, (citekey, LibrarySource.WithBody(literal = false)))(shown => answered(Card.of(shown)))
      }
    case Item.Article(slug) =>
      held.allowed[Permission.ResearchRead].foreach { allowed =>
        given Allowed[Permission.ResearchRead] = allowed
        val request = Request.of(ArticleOperations, ArticleOperations.GetArticle, transport)
        once(request, (slug, ResearchArticle.Brief(literal = true), None))(shown => answered(Card.of(shown)))
      }
    case Item.Place(id) =>
      held.allowed[Permission.CatalogueRead].foreach { allowed =>
        given Allowed[Permission.CatalogueRead] = allowed
        val request = Request.of(PlacesOperations, PlacesOperations.Show, transport)
        once(request, (id, None, Some(true)))(detail => answered(Card.of(detail)))
      }
    case Item.Event(id) =>
      held.allowed[Permission.CatalogueRead].foreach { allowed =>
        given Allowed[Permission.CatalogueRead] = allowed
        val request = Request.of(EventsOperations, EventsOperations.Show, transport)
        once(request, id)(entry => answered(Card.of(entry)))
      }

  private def once[I, O](request: Request[I, O], input: I)(answered: O => Unit): Unit =
    val owner = new ManualOwner
    val _ = request.state.foreach {
      case Loaded.Ready(answer) =>
        answered(answer)
        owner.killSubscriptions()
      case Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => owner.killSubscriptions()
      case Loaded.Idle | Loaded.Loading(_)                           => ()
    }(using owner)
    request.run(input)

  enum Pause derives CanEqual:
    case Configured
    case Immediate

    def settle[A](asked: EventStream[A], settings: UiConfig): EventStream[A] = this match
      case Configured => asked.settled(Delay.configured(settings.debounce.previewMs))
      case Immediate  => asked

  enum Item derives CanEqual:
    case Source(citekey: Citekey)
    case Article(slug: Slug)
    case Place(id: CataloguePlace.Id)
    case Event(id: CatalogueEvent.Id)

    def address: String = this match
      case Source(citekey) => Item.at("source", citekey)
      case Article(slug)   => Item.at("article", slug)
      case Place(id)       => Item.at("place", id)
      case Event(id)       => Item.at("event", id)

  object Item:
    private def at[T](kind: String, key: T)(using dom: DomValue[T]): String =
      s"/$kind/${encodeURIComponent(dom.write(key))}"

    def of(address: String): Option[Item] =
      val path = address.takeWhile(character => character != '?' && character != '#')
      path.split('/').toVector.filter(_.nonEmpty) match
        case Vector("source", key)  => decoded[Citekey](key).map(Source(_))
        case Vector("article", key) => decoded[Slug](key).map(Article(_))
        case Vector("place", key)   => decoded[CataloguePlace.Id](key).map(Place(_))
        case Vector("event", key)   => decoded[CatalogueEvent.Id](key).map(Event(_))
        case _                      => None

    private def decoded[T](segment: String)(using dom: DomValue[T]): Option[T] =
      try Option.when(segment.nonEmpty)(decodeURIComponent(segment)).flatMap(text => dom.read(text).toOption)
      catch case _: JavaScriptException => None

  final case class Card(title: String, lines: Vector[String], text: Option[String]) derives CanEqual

  object Card:
    private def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)

    def joined(parts: String*): Vector[String] =
      Vector(parts.filter(_.nonEmpty).mkString(" · ")).filter(_.nonEmpty)

    def of(shown: LibrarySource.Shown): Card =
      val source = shown.source
      Card(
        title = written(source.title),
        lines = joined(source.authors.map(written(_)).mkString(", "), source.year.fold("")(_.reckoned)) ++
          joined(Year.span(start = source.periodStart, end = source.periodEnd), s"${shown.findings.size} findings"),
        text = source.summary.map(written(_))
      )

    def of(shown: ResearchArticle.Shown): Card =
      val article = shown.article
      Card(
        title = written(article.title),
        lines = joined(written(article.kind), Year.span(start = article.periodStart, end = article.periodEnd)),
        text = article.summary.map(written(_))
      )

    def of(detail: CataloguePlace.Detail): Card =
      val place = detail.place
      Card(
        title = written(place.label),
        lines = joined(written(place.kind), Year.span(start = place.periodStart, end = place.periodEnd)) ++
          joined(
            s"${written(detail.findings)} findings",
            detail.parents.headOption.fold("")(parent => s"in ${written(parent.label)}")
          ),
        text = detail.descriptions.headOption.map(description => written(description.text))
      )

    def of(entry: CatalogueEvent.Entry): Card =
      val event = entry.event
      Card(
        title = written(event.label),
        lines = joined(
          written(event.kind),
          Year.span(start = event.timeSpan.notBefore, end = event.timeSpan.notAfter),
          written(event.historicity)
        ),
        text = event.description.map(written(_))
      )

  def view(card: Card): HtmlElement =
    div(
      div(Classes.of(Class.PreviewTitle), card.title),
      card.lines.map(line => p(Classes.of(Class.Muted), line)),
      card.text.fold(emptyNode)(text => p(Classes.of(Class.PreviewText), text))
    )

  final case class Anchored(item: Item, x: Px, y: Px) derives CanEqual

  def within(card: HTMLElement, event: DomEvent): Boolean = event.target match
    case node: Element => card.contains(node)
    case _             => false

  def anchored(event: DomEvent): Option[Anchored] = event.target match
    case element: Element =>
      Option(element.closest("a[href]")).flatMap { link =>
        Item.of(link.getAttribute("href")).map { item =>
          val box = link.getBoundingClientRect()
          Anchored(item, x = Px.of(box.left), y = Px.of(box.bottom))
        }
      }
    case _ => None

  final case class Cache(capacity: Int, order: Vector[Item], held: Map[Item, Card]):
    def holds(item: Item): Boolean = held.contains(item)

    def get(item: Item): Option[Card] = held.get(item)

    def put(item: Item, card: Card): Cache =
      val recent = (order.filterNot(_ == item) :+ item).takeRight(capacity.max(1))
      Cache(capacity, recent, recent.flatMap(kept => (held + (item -> card)).get(kept).map(kept -> _)).toMap)

  object Cache:
    def empty(capacity: Int): Cache = Cache(capacity, Vector.empty, Map.empty)

  def capacity(settings: UiConfig): Int =
    summon[DomValue[UiConfig.Rows]].write(settings.pageSize).toIntOption.fold(1)(_.max(1))

  def place(card: HTMLElement, at: Anchored): Unit =
    card.writeProperty(s"--${Token.PreviewX.name}", at.x)
    card.writeProperty(s"--${Token.PreviewY.name}", at.y)
