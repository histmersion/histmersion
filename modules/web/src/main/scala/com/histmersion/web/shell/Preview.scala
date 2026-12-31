package com.histmersion
package web.shell

import api.catalogue.events.{Event as CatalogueEvent, EventsOperations}
import api.catalogue.pictures.CardPicture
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
import web.explore.{Delay, EventKind, MarkerGlyph, MediaPopup}
import web.explore.Delay.settled
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.widgets.StatusBadge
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
      child <-- shown.map(_.map(_._2)).distinct.map(_.fold(emptyNode)(Preview.view))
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

  final case class Card(
      title: String,
      lines: Vector[String],
      text: Option[String],
      icon: Option[MarkerGlyph] = None,
      tier: Option[Card.Tier] = None,
      identifier: Option[String] = None,
      chips: Vector[String] = Vector.empty,
      where: Option[String] = None,
      status: Option[LibrarySource.Status] = None,
      facts: Vector[String] = Vector.empty,
      links: Vector[Card.Link] = Vector.empty,
      picture: Option[Card.Picture] = None
  ) derives CanEqual

  object Card:
    enum Tier(val label: String) derives CanEqual:
      case Attested extends Tier("attested")
      case Catalogue extends Tier("catalogue only")

    object Tier:
      def looks(tier: Tier): Seq[Class] = tier match
        case Attested  => Seq.empty
        case Catalogue => Seq(Class.TierCatalogue)

    final case class Link(label: String, address: String) derives CanEqual

    final case class Picture(address: String, credit: String) derives CanEqual

    private def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)

    def summaryMost: Int = 300

    def joined(parts: String*): Vector[String] =
      Vector(parts.filter(_.nonEmpty).mkString(" · ")).filter(_.nonEmpty)

    def summarised(text: String): String =
      val trimmed = text.trim
      if trimmed.length > summaryMost then trimmed.take(summaryMost - 1) + "…" else trimmed

    def counted(count: Int, word: String): String = if count == 1 then s"1 $word" else s"$count ${word}s"

    def picture(pictures: Vector[CardPicture]): Option[Picture] =
      pictures.headOption.flatMap(shown =>
        MediaPopup
          .local(written(shown.url))
          .map(address =>
            Picture(
              address = address,
              credit = (Vector(written(shown.credit)) ++ shown.license.map(written(_)).toVector)
                .filter(_.nonEmpty)
                .mkString(" · ")
            )
          )
      )

    def of(shown: LibrarySource.Shown): Card =
      val source = shown.source
      Card(
        title = written(source.title),
        lines = joined(
          source.authors.map(written(_)).mkString(", "),
          source.year.fold("")(_.reckoned),
          source.venue.fold("")(written(_))
        ),
        text = source.summary.map(summary => summarised(written(summary))).filter(_.nonEmpty),
        icon = Some(MarkerGlyph.FileText),
        identifier = Some(source.doi.map(written(_)).filter(_.trim.nonEmpty).getOrElse(written(source.citekey))),
        chips = source.topics.map(written(_)) ++ source.tags.map(written(_)),
        where = Some(
          Vector(
            source.regions.map(written(_)).mkString(", "),
            Year.span(start = source.periodStart, end = source.periodEnd)
          ).filter(_.nonEmpty).mkString(" · ")
        ).filter(_.nonEmpty),
        status = Some(source.status),
        facts = Vector(counted(shown.findings.size, "finding")),
        picture = picture(shown.illustration.toVector)
      )

    def of(shown: ResearchArticle.Shown): Card =
      val article = shown.article
      Card(
        title = written(article.title),
        lines = joined(written(article.kind)),
        text = article.summary.map(summary => summarised(written(summary))).filter(_.nonEmpty),
        icon = Some(MarkerGlyph.BookOpen),
        identifier = Some(written(article.slug)),
        where = Some(Year.span(start = article.periodStart, end = article.periodEnd)).filter(_.nonEmpty)
      )

    def of(detail: CataloguePlace.Detail): Card =
      val place = detail.place
      val record = detail.record
      Card(
        title = written(place.label),
        lines = joined(written(place.kind), Year.span(start = place.periodStart, end = place.periodEnd)),
        text = detail.descriptions.headOption.map(description => written(description.text)),
        icon = Some(detail.siteType.fold(MarkerGlyph.Site)(kind => MarkerGlyph.site(Some(written(kind))))),
        identifier = Some(written(place.id)),
        where = Option.when(detail.parents.nonEmpty)(
          s"part of ${detail.parents.map(parent => written(parent.label)).mkString(", ")}"
        ),
        facts = detail.counts.toVector.map(counts =>
          Vector(
            counted(written(counts.sources).toIntOption.getOrElse(0), "source"),
            counted(written(counts.findings).toIntOption.getOrElse(0), "finding"),
            counted(written(counts.articles).toIntOption.getOrElse(0), "article"),
            counted(written(counts.events).toIntOption.getOrElse(0), "event")
          ).mkString(" · ")
        ) ++
          record.dateSource.map(source => s"Dates from: ${written(source)}").toVector ++
          Option
            .when(record.periods.nonEmpty)(
              s"Time periods: ${record.periods.flatMap(_.label).map(written(_)).mkString(", ")}"
            )
            .filter(_ != "Time periods: ")
            .toVector ++
          Option
            .when(record.designations.nonEmpty)(
              s"Heritage designations: ${record.designations.map(designation => designation.label.fold(written(designation.id))(written(_))).mkString(", ")}"
            )
            .toVector ++
          Option
            .when(record.registers.nonEmpty)(
              s"Listed in: ${record.registers.map(register => s"${written(register.property)}: ${written(register.id)}").mkString(", ")}"
            )
            .toVector,
        picture = picture(detail.media)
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
        text = event.description.map(description => summarised(written(description))).filter(_.nonEmpty),
        icon = Some(EventKind.of(Some(written(event.kind))).glyph),
        tier = Some(if written(entry.tier) == "catalogue" then Tier.Catalogue else Tier.Attested),
        identifier = Some(written(event.id)),
        where = entry.parent.map(parent => s"part of ${written(parent.label)}"),
        links = entry.wikidata.toVector.map(item =>
          Link(
            label = s"Wikidata ${written(item)}",
            address = s"https://www.wikidata.org/wiki/${encodeURIComponent(written(item))}"
          )
        ),
        picture = picture(entry.media)
      )

  def view(card: Card): HtmlElement =
    div(
      div(
        Classes.of(Class.PreviewTitle),
        card.icon.fold(emptyNode)(shown => glyph(shown)),
        card.title,
        card.tier.fold(emptyNode)(tier => span(Classes.of((Class.CiteTipTier +: Card.Tier.looks(tier))*), tier.label))
      ),
      card.lines.map(line => div(Classes.of(Class.CiteTipMeta), line)),
      card.picture.fold(emptyNode)(shown =>
        figure(
          Classes.of(Class.CiteTipMedia),
          img(Classes.of(Class.CiteTipThumb), src := shown.address, alt := card.title),
          if shown.credit.isEmpty then emptyNode else figCaption(Classes.of(Class.CiteTipCredit), shown.credit)
        )
      ),
      card.identifier.fold(emptyNode)(identifier => div(Classes.of(Class.CiteTipIdent), identifier)),
      if card.chips.isEmpty then emptyNode
      else div(Classes.of(Class.CiteTipChips), card.chips.map(chip => span(Classes.of(Class.Chip), chip))),
      card.where.fold(emptyNode)(where => div(Classes.of(Class.CiteTipGeo), where)),
      card.status.fold(emptyNode)(status => div(Classes.of(Class.CiteTipStatus), StatusBadge(status))),
      card.facts.map(fact => div(Classes.of(Class.CiteTipFact), fact)),
      if card.links.isEmpty then emptyNode
      else
        div(
          Classes.of(Class.CiteTipLinks),
          card.links.flatMap(link =>
            MediaPopup
              .link(link.address)
              .map(address =>
                a(
                  Classes.of(Class.CiteTipLink),
                  href := address,
                  target := "_blank",
                  rel := "noopener noreferrer",
                  s"${link.label} ↗"
                )
              )
          )
        )
      ,
      card.text.fold(emptyNode)(text => p(Classes.of(Class.PreviewText), text))
    )

  def glyph(shown: MarkerGlyph, extra: Class*): SvgElement =
    svg.svg(
      Classes.drawn((Class.CiteTipIcon +: extra)*),
      svg.viewBox := "0 0 24 24",
      aria.hidden := true,
      shown.paths.map(path => svg.path(svg.d := path))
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
