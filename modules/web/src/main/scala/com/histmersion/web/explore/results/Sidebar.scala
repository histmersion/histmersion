package com.histmersion
package web.explore.results

import api.catalogue.events.{Event, EventsOperations}
import api.catalogue.places.{Place, PlacesOperations}
import api.kernel.operation.Permission
import api.kernel.problem.Error
import api.kernel.style.{Class, Token}
import api.kernel.time.Year
import api.library.Citekey
import api.library.search.{Histogram, Search, SearchOperations}
import api.media.assets.Asset
import api.media.pictures.{Picture, PictureOperations}
import api.personal.Target
import api.research.articles.{ArticleOperations, Listing, Review, Slug}
import api.settings.instance.UiConfig
import kernel.boundary.dom.DomValue
import kernel.boundary.dom.DomValue.writeProperty
import web.explore.{Delay, Filter, MapPoints, MarkerGlyph, Pick}
import web.explore.Delay.settled
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.kernel.route.HashState
import web.layout.{Drawer, MobileChrome, Sheet}
import web.library.MyLibrary
import web.shell.{Preview, Route}
import web.widgets.{Icon, StatusBadge}
import web.windows.{Px, UiState, WindowKey}

import com.raquo.laminar.api.L.*
import org.scalajs.dom.{document, window, Element, HTMLElement, KeyboardEvent, MouseEvent, PointerEvent}

import java.util.Locale

final class Sidebar(
    hash: HashState[UiState],
    open: WindowKey => Unit,
    held: Entitlements,
    transport: Fetcher,
    config: UiConfig,
    pictured: Picture => Unit,
    picked: Var[Option[Pick]],
    zoom: Pick => Unit,
    activate: MapPoints => Unit,
    personal: MyLibrary^
):
  import Sidebar.given

  private val filter: Signal[Filter] = hash.current.map(_.filter.asking).distinct
  private val tab: Signal[Sidebar.Tab] = hash.current.map(_.tab).distinct

  private def choose(shown: Sidebar.Tab): Unit = hash.update(_.choosing(shown).unpresented)

  private val presented: Signal[Option[Preview.Item]] = hash.current.map(_.detail).distinct
  private val picking: Signal[Option[Pick]] =
    picked.signal.combineWith(presented).map((pick, detail) => pick.filter(_ => detail.isEmpty))
  private val listing: Signal[Boolean] = presented.combineWith(picked.signal).map(_.isDefined || _.isDefined)

  private def refine(change: Filter => Filter): Unit = hash.update(_.filtered(change))

  private val resized: Var[Option[Px]] = Var(None)
  private val sheet: Signal[Sheet] = hash.current.map(_.sheet).distinct
  private val grip: Var[Option[Sheet.Grip]] = Var(None)
  private val pulling: Var[Option[Px]] = Var(None)
  private val gesture: Var[Option[Sidebar.Drag]] = Var(None)
  private val grouping: Var[Option[Grouping]] = Var(None)
  private val opened: Var[Set[Vector[Histogram.Node.Key]]] = Var(Set.empty)

  private def limit: Option[Search.Count] = Some(Search.Count.lift.rewrapped(config.pageSize))

  private def pageRows: Int = Sidebar.counted(config.pageSize).getOrElse(1)

  def element: HtmlElement =
    asideTag(
      Classes.of(Class.ExploreSidebar),
      Classes.bound(sheet.combineWith(pulling.signal).map((shown, live) => Sidebar.sheetClasses(shown, live))),
      inContext(element =>
        Seq(
          resized.signal --> (shown => shown.foreach(px => element.ref.writeProperty(s"--${Token.SidebarW.name}", px))),
          pulling.signal --> (live => live.foreach(px => element.ref.writeProperty(s"--${Token.SheetLive.name}", px)))
        )
      ),
      handle,
      resizer,
      counting,
      child.maybe <-- presented.map(_.map(detail)),
      child.maybe <-- picking.map(_.map(pickView)),
      div(
        Classes.of(Class.ResultsHead),
        Classes.when(listing, Class.IsHidden),
        div(
          Classes.of(Class.BtnGroup),
          role := "group",
          aria.label := "Where",
          scopeButton(Filter.Scope.InView, name = "On the map", hint = "Only what lies in the map's view"),
          scopeButton(Filter.Scope.Anywhere, name = "Everywhere", hint = "Wherever it is")
        ),
        label(
          Classes.of(Class.ResultsSort),
          Classes.when(tab.map(_ != Sidebar.Tab.Sources), Class.IsHidden),
          span(Classes.of(Class.Muted), "Sort by"),
          sortChoice
        )
      ),
      titleFilter,
      div(
        Classes.of(Class.Toolbar, Class.ResultsTabs),
        Classes.when(listing, Class.IsHidden),
        role := "tablist",
        div(Classes.of(Class.BtnGroup), Sidebar.Tab.values.toVector.map(tabButton))
      ),
      div(Classes.of(Class.ResultsBody), Classes.when(listing, Class.IsHidden), child <-- tab.map(content))
    )

  private def detail(item: Preview.Item): HtmlElement =
    val card: Var[Option[Preview.Card]] = Var(None)
    div(
      Classes.of(Class.ResultDetail),
      div(
        Classes.of(Class.DetailBar),
        button(
          typ := "button",
          Classes.of(Class.Btn, Class.BtnGhost, Class.BtnSm),
          "← Results",
          onClick --> (_ => hash.update(_.unpresented))
        ),
        div(
          Classes.of(Class.BtnGroup),
          Sidebar
            .pinned(item)
            .fold(emptyNode)(key =>
              button(
                typ := "button",
                Classes.of(Class.Btn, Class.BtnSm),
                title := s"Keep this ${Sidebar.kind(item)} open in a window over the map",
                "Pin as window",
                onClick --> (_ => open(key))
              )
            ),
          a(
            Classes.of(Class.Btn, Class.BtnSm),
            href := item.address,
            target := "_blank",
            rel := "noopener",
            Icon.NewTab.element,
            "New tab"
          )
        )
      ),
      child.maybe <-- card.signal.map(_.flatMap(shown => MyLibrary.present[Target.Title](shown.title)).map { title =>
        val target = MyLibrary.presented(item)
        div(
          Classes.of(Class.DetailMarks),
          personal.menu.on(
            s"Actions: ${Sidebar.written(title)}",
            MyLibrary.Item(target, item.address, title, None)
          ),
          personal.marking(target, title, held)
        )
      }),
      child <-- card.signal.map {
        case None        => p(Classes.of(Class.Muted), "Loading…")
        case Some(shown) =>
          div(Classes.of(Class.DetailCard), Preview.view(shown))
      },
      onMountCallback(_ => Preview.fetch(transport, item, held)(found => card.set(Some(found))))
    )

  private def pickView(pick: Pick): HtmlElement =
    div(
      Classes.of(Class.Pick),
      div(
        Classes.of(Class.PickHead),
        button(
          typ := "button",
          Classes.of(Class.Btn, Class.BtnBare, Class.BtnSm),
          "◀ back to results",
          onClick --> (_ => picked.set(None))
        ),
        div(Classes.of(Class.PickTitle), pick.title),
        button(
          typ := "button",
          Classes.of(Class.Btn, Class.BtnSm, Class.PickZoom),
          "zoom to cluster",
          onClick --> (_ => zoom(pick))
        )
      ),
      div(
        Classes.of(Class.ResultsList),
        role := "list",
        Sidebar.roving(s".${Class.Hit.name}"),
        pick.sources.map(pickedSource),
        pick.others.map(pickedPoint)
      )
    )

  private def pickedSource(source: Pick.Source): HtmlElement =
    val item = Preview.Item.Source(source.citekey)
    articleTag(
      Classes.of(Class.Hit),
      role := "listitem",
      tabIndex := 0,
      Sidebar.activating --> (_ => open(WindowKey.Source(source.citekey))),
      onClick.filter(event => !Sidebar.inControl(event)) --> (_ => open(WindowKey.Source(source.citekey))),
      div(
        Classes.of(Class.Citekey),
        Preview.glyph(MarkerGlyph.FileText, Class.PickIcon),
        a(
          href := item.address,
          Sidebar.written(source.citekey),
          onClick.filter(Route.plain).preventDefault.stopPropagation --> (_ => open(WindowKey.Source(source.citekey)))
        )
      ),
      div(Classes.of(Class.HitTitle), source.title),
      p(Classes.of(Class.HitMeta), source.meta),
      p(Classes.of(Class.HitSnippet), source.claim(Sidebar.claimShown))
    )

  private def pickedPoint(point: MapPoints): HtmlElement =
    articleTag(
      Classes.of(Class.Hit),
      role := "listitem",
      tabIndex := 0,
      Sidebar.activating --> (_ => activate(point)),
      onClick --> (_ => activate(point)),
      div(
        Classes.of(Class.HitTitle),
        Preview.glyph(MarkerGlyph.of(point.kind, point.properties), Class.PickIcon),
        point.title
      ),
      p(Classes.of(Class.HitMeta), MapPoints.hover(point.properties))
    )

  private def scopeButton(scope: Filter.Scope, name: String, hint: String): HtmlElement =
    val on = filter.map(_.scope == scope)
    button(
      typ := "button",
      Classes.of(Class.Btn, Class.BtnToggle, Class.BtnSm),
      Classes.when(on, Class.IsCurrent),
      aria.pressed <-- on.map(_.toString),
      title := hint,
      name,
      onClick --> (_ => refine(_.scoped(scope)))
    )

  private def titleFilter: HtmlElement =
    val typed: EventBus[String] = EventBus()
    input(
      typ := "search",
      Classes.of(Class.Field, Class.ResultsTitle),
      Classes.when(listing, Class.IsHidden),
      placeholder := "filter by title…",
      aria.label := "filter by title",
      value <-- hash.current.map(_.filter.title.fold("")(Sidebar.written)).distinct,
      onInput.mapToValue --> typed.writer,
      typed.events.settled(Delay.configured(config.debounce.searchMs)) --> (text =>
        refine(_.titled(Sidebar.titlePart(text)))
      )
    )

  private val counts: Var[Map[Sidebar.Tab, String]] = Var(Map.empty)

  private def counter[I, O](
      tab: Sidebar.Tab,
      request: Request[I, O],
      asked: Filter => Option[I],
      total: O => String
  ): HtmlElement =
    div(
      request.state --> {
        case Loaded.Ready(found)                                       => counts.update(_.updated(tab, total(found)))
        case Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => counts.update(_ - tab)
        case Loaded.Idle | Loaded.Loading(_)                           => ()
      },
      filter.map(asked).distinct --> {
        case Some(input) => request.run(input)
        case None        => counts.update(_.updated(tab, "0"))
      }
    )

  private def counting: HtmlElement =
    div(
      Classes.of(Class.IsHidden),
      held.allowed[Permission.LibraryRead].fold(emptyNode)(sourcesCounted),
      held.allowed[Permission.ResearchRead].fold(emptyNode)(articlesCounted),
      held.allowed[Permission.CatalogueRead].fold(emptyNode)(eventsCounted),
      held.allowed[Permission.CatalogueRead].fold(emptyNode)(placesCounted),
      held.allowed[Permission.MediaRead].fold(emptyNode)(picturesCounted)
    )

  private def sourcesCounted(allowed: Allowed[Permission.LibraryRead]): HtmlElement =
    given Allowed[Permission.LibraryRead] = allowed
    counter(
      Sidebar.Tab.Sources,
      Request.of(SearchOperations, SearchOperations.Sources, transport),
      shown => Some((shown.asked(limit = Some(Search.Count(1)), offset = None), None)),
      found => Sidebar.written(found.total)
    )

  private def articlesCounted(allowed: Allowed[Permission.ResearchRead]): HtmlElement =
    given Allowed[Permission.ResearchRead] = allowed
    counter(
      Sidebar.Tab.Articles,
      Request.of(ArticleOperations, ArticleOperations.ListArticles, transport),
      shown =>
        Some(
          Listing.Asked(
            sources = shown.asked(limit = Some(Search.Count(1)), offset = None),
            kind = None,
            text = None,
            goal = None
          )
        ),
      listed => Sidebar.written(listed.total)
    )

  private def eventsCounted(allowed: Allowed[Permission.CatalogueRead]): HtmlElement =
    given Allowed[Permission.CatalogueRead] = allowed
    counter(
      Sidebar.Tab.Events,
      Request.of(EventsOperations, EventsOperations.Events, transport),
      shown => Some(Sidebar.eventsAsked(shown, limit = Some(EventsOperations.Limit(1)), offset = None)),
      page => Sidebar.written(page.total)
    )

  private def placesCounted(allowed: Allowed[Permission.CatalogueRead]): HtmlElement =
    given Allowed[Permission.CatalogueRead] = allowed
    counter(
      Sidebar.Tab.Places,
      Request.of(PlacesOperations, PlacesOperations.Search, transport),
      shown =>
        Sidebar
          .placesQuery(shown, config.placeSearchLetters)
          .map(query => (Some(query), None, Some(PlacesOperations.Limit.lift.rewrapped(config.pageSize)))),
      hits => hits.size.toString
    )

  private def picturesCounted(allowed: Allowed[Permission.MediaRead]): HtmlElement =
    given Allowed[Permission.MediaRead] = allowed
    counter(
      Sidebar.Tab.Pictures,
      Request.of(PictureOperations, PictureOperations.List, transport),
      shown => Some((Sidebar.picturesAsked(shown), (Some(Picture.Limit(1)), None))),
      page => Sidebar.written(page.total)
    )

  private def tabButton(each: Sidebar.Tab): HtmlElement =
    button(
      typ := "button",
      role := "tab",
      Classes.of(Class.Btn, Class.BtnToggle),
      Classes.when(tab.map(_ == each), Class.IsCurrent),
      aria.selected <-- tab.map(_ == each),
      each.label,
      child <-- counts.signal
        .map(_.get(each))
        .distinct
        .map(_.fold(emptyNode)(n => span(Classes.of(Class.TabCount), n))),
      onClick --> (_ => choose(each))
    )

  private def handle: HtmlElement =
    val dragged: Var[Boolean] = Var(false)
    button(
      typ := "button",
      Classes.of(Class.SheetHandle),
      aria.label <-- sheet.map(_.handleLabel),
      title <-- sheet.map(_.handleLabel),
      span(Classes.of(Class.SheetGrip)),
      inContext { element =>
        Seq(
          onPointerDown --> { event =>
            element.ref.setPointerCapture(event.pointerId)
            dragged.set(false)
            pulling.set(None)
            grip.set(
              MobileChrome
                .token[Px](element.ref, Token.SheetDragLeast)
                .map(least => Sheet.Grip(start = Sidebar.down(event), least = least))
            )
          },
          onPointerMove --> { event =>
            grip.now().filter(_.dragged(Sidebar.down(event))).foreach { _ =>
              dragged.set(true)
              pulling.set(
                MobileChrome
                  .token[Px](element.ref, Token.SheetPeek)
                  .map(peek => Sheet.live(pointer = Sidebar.down(event), whole = Sidebar.tall(), peek = peek))
              )
            }
          },
          onPointerUp --> { event =>
            val released =
              Option.when(dragged.now())(Sheet.Share.above(pointer = Sidebar.down(event), whole = Sidebar.tall()))
            grip.set(None)
            pulling.set(None)
            released.foreach(share => Sidebar.stops(element.ref).foreach(stops => settle(Some(share), stops)))
          },
          onPointerCancel --> { _ =>
            grip.set(None)
            pulling.set(None)
            dragged.set(false)
          },
          onClick --> { _ =>
            if dragged.now() then dragged.set(false)
            else hash.update(_.sheeted(_.next))
          }
        )
      }
    )

  private def settle(released: Option[Sheet.Share], stops: Sheet.Stops): Unit =
    hash.update(_.sheeted(current => Sheet.settled(current, released, stops)))

  private def resizer: HtmlElement =
    div(
      Classes.of(Class.SidebarResize),
      role := "separator",
      tabIndex := 0,
      aria.label := "Resize the results",
      aria.orientation := "vertical",
      inContext { element =>
        def aside: HTMLElement = element.ref.parentElement
        def described(): Unit =
          Sidebar.reach(aside).foreach { reach =>
            element.ref.setAttribute("aria-valuemin", Sidebar.whole(reach.least))
            element.ref.setAttribute("aria-valuemax", Sidebar.whole(reach.most))
          }
          element.ref.setAttribute("aria-valuenow", Sidebar.whole(Sidebar.shown(aside)))
        Seq(
          onMountCallback(_ => described()),
          resized.signal --> (_ => described()),
          onKeyDown --> { event =>
            Sidebar
              .reach(aside)
              .flatMap(_.keyed(Sidebar.shown(aside), event.key, event.shiftKey))
              .foreach { width =>
                event.preventDefault()
                resized.set(Some(width))
              }
          },
          onPointerDown --> { event =>
            element.ref.setPointerCapture(event.pointerId)
            gesture.set(Some(Sidebar.Drag(start = Sidebar.pointer(event), width = Sidebar.shown(aside))))
          },
          onPointerMove --> (event =>
            gesture.now().foreach(drag => resized.set(Some(drag.to(Sidebar.pointer(event)))))
          ),
          onPointerUp --> (_ => gesture.set(None)),
          onPointerCancel --> (_ => gesture.set(None)),
          lostPointerCapture --> (_ => gesture.set(None))
        )
      }
    )

  private def content(shown: Sidebar.Tab): HtmlElement = shown match
    case Sidebar.Tab.Sources  => held.allowed[Permission.LibraryRead].fold(Sidebar.refused)(sources)
    case Sidebar.Tab.Articles => held.allowed[Permission.ResearchRead].fold(Sidebar.refused)(articles)
    case Sidebar.Tab.Events   => held.allowed[Permission.CatalogueRead].fold(Sidebar.refused)(events)
    case Sidebar.Tab.Places   => held.allowed[Permission.CatalogueRead].fold(Sidebar.refused)(places)
    case Sidebar.Tab.Pictures => held.allowed[Permission.MediaRead].fold(Sidebar.refused)(pictures)

  private def sources(allowed: Allowed[Permission.LibraryRead]): HtmlElement =
    given Allowed[Permission.LibraryRead] = allowed
    div(
      div(
        Classes.of(Class.Toolbar),
        div(
          Classes.of(Class.BtnGroup),
          groupButton(None, "List"),
          Grouping.values.toVector.map(by => groupButton(Some(by), by.label))
        )
      ),
      child <-- grouping.signal.map {
        case Some(by) => tree(by)
        case None     => sourceList
      }
    )

  private def groupButton(by: Option[Grouping], label: String): HtmlElement =
    button(
      typ := "button",
      Classes.of(Class.Btn, Class.BtnToggle),
      Classes.when(grouping.signal.map(_ == by), Class.IsCurrent),
      label,
      onClick --> (_ => grouping.set(by))
    )

  private def sortChoice: HtmlElement =
    select(
      Classes.of(Class.Field),
      aria.label := "Sort the sources",
      Filter.Order.values.toVector.map(order => option(value := order.word, order.label)),
      controlled(
        value <-- filter.map(_.order.getOrElse(Filter.Order.Relevance).word),
        onChange.mapToValue --> (word => refine(_.sorted(Filter.Order.worded(word))))
      )
    )

  private def sourceList(using Allowed[Permission.LibraryRead]): HtmlElement =
    val size = limit
    Sidebar.listing[(Search.Asked, Option[Search.Verbose]), Search.Found, Search.Hit, Search.Count, Citekey](
      filter = filter,
      request = Request.of(SearchOperations, SearchOperations.Sources, transport),
      page = found => (found.hits, found.next),
      first = shown => (shown.asked(limit = size, offset = None), None),
      next = (shown, offset) => (shown.asked(limit = size, offset = Some(offset)), None),
      total = found => Sidebar.counted(found.total),
      noun = Tally.Noun.Source,
      pageRows = pageRows,
      row = sourceRow
    )

  private def sourceRow(hit: Search.Hit): HtmlElement =
    val listed = hit.source
    val citekey = listed.citekey
    val item = Preview.Item.Source(citekey)
    val why = hit.why.map(Sidebar.written(_)).filterNot(Sidebar.aboutPeriod)
    val matches = hit.matched.take(Sidebar.matchesShown)
    articleTag(
      Classes.of(Class.Hit, Class.HasActions),
      role := "listitem",
      tabIndex := 0,
      Sidebar.activating --> (_ => present(item)),
      onClick.filter(event => !Sidebar.inControl(event)) --> (_ => present(item)),
      a(
        Classes.of(Class.Citekey),
        href := item.address,
        Sidebar.idLabel(listed),
        onClick.filter(Route.plain).preventDefault.stopPropagation --> (_ => open(WindowKey.Source(citekey)))
      ),
      a(
        Classes.of(Class.HitTitle),
        href := item.address,
        Sidebar.written(listed.title),
        onClick.filter(Route.plain).preventDefault.stopPropagation --> (_ => present(item))
      ),
      p(Classes.of(Class.HitMeta), Sidebar.meta(listed)),
      listed.snippet.fold(emptyNode)(snippet => p(Classes.of(Class.HitSnippet), Sidebar.written(snippet))),
      if why.isEmpty then emptyNode else ul(Classes.of(Class.HitWhy), why.map(reason => li(reason))),
      if matches.isEmpty then emptyNode
      else
        div(
          Classes.of(Class.HitMatches),
          span(Classes.of(Class.Muted), "matches:"),
          ul(
            matches.map(Sidebar.matched) ++
              Option
                .when(hit.matched.size > matches.size)(
                  li(Classes.of(Class.Muted), s"+${hit.matched.size - matches.size} more")
                )
                .toVector
          )
        )
      ,
      personal.menu
        .on(s"Actions: ${Sidebar.written(listed.title)}", Sidebar.marked(item, Sidebar.written(listed.title))),
      div(
        Classes.of(Class.RowActions),
        personal.bookmarkIcon(Sidebar.marked(item, Sidebar.written(listed.title)), held),
        button(
          typ := "button",
          Classes.of(Class.Btn, Class.BtnBare, Class.BtnIcon, Class.BtnSm),
          title := "Open in a window",
          aria.label := s"Open ${Sidebar.written(listed.title)} in a window",
          Icon.NewTab.element,
          onClick.stopPropagation --> (_ => open(WindowKey.Source(citekey)))
        )
      )
    )

  private def present(item: Preview.Item): Unit = hash.update(_.presenting(item))

  private def tree(by: Grouping)(using Allowed[Permission.LibraryRead]): HtmlElement =
    val request = Request.of(SearchOperations, SearchOperations.Timeline, transport)
    div(
      Classes.of(Class.Results),
      filter.map(grouped(_, by)).distinct --> (asked => request.run(asked)),
      p(Classes.bound(request.state.map(Sidebar.statusClasses)), child.text <-- request.state.map(Sidebar.treeLine)),
      ul(
        Classes.of(Class.Tree),
        role := "tree",
        aria.label := s"Sources by ${by.label.toLowerCase(Locale.ROOT)}",
        Sidebar.roving(s".${Class.TreeLabel.name}"),
        children <-- request.state.map(_.shown.fold(Vector.empty[Histogram.Node])(_.tree).map(node(_, Vector.empty)))
      )
    )

  private def grouped(shown: Filter, by: Grouping): Histogram.Asked =
    Histogram.Asked(
      by = Some(by.axis),
      unit = None,
      filter = shown.asked(limit = None, offset = None),
      depth = Some(Histogram.Depth.lift.rewrapped(config.treeDepth)),
      asOf = None,
      samples = Some(Histogram.Samples.lift.rewrapped(config.treeSamples)),
      size = None
    )

  private def node(shown: Histogram.Node, above: Vector[Histogram.Node.Key]): HtmlElement =
    val path = above :+ shown.key
    val openable = shown.children.nonEmpty || shown.samples.nonEmpty
    val unfolded = opened.signal.map(_.contains(path)).distinct
    li(
      Classes.of(Class.TreeNode),
      role := "treeitem",
      if openable then aria.expanded <-- unfolded else emptyMod,
      div(
        Classes.of(Class.TreeHead),
        button(
          typ := "button",
          Classes.of(Class.Btn, Class.BtnIcon, Class.TreeToggle),
          tabIndex := -1,
          disabled := !openable,
          aria.label <-- unfolded.map(shownNow => if shownNow then "Fold" else "Unfold"),
          child.text <-- unfolded.map(shownNow => Sidebar.fold(openable = openable, open = shownNow)),
          onClick --> (_ => opened.update(Sidebar.toggled(path)))
        ),
        button(
          typ := "button",
          Classes.of(Class.Btn, Class.TreeLabel),
          Sidebar.written(shown.label),
          onClick --> (_ => refine(Sidebar.drilled(shown))),
          onKeyDown.filter(_ => openable) --> { event =>
            Sidebar.unfolding(event.key, opened.now().contains(path)).foreach { unfold =>
              event.preventDefault()
              opened.update(held => if unfold then held + path else held - path)
            }
          }
        ),
        span(Classes.of(Class.TreeCount), Sidebar.written(shown.count))
      ),
      branches(shown, path, unfolded),
      samples(shown, unfolded)
    )

  private def branches(shown: Histogram.Node, path: Vector[Histogram.Node.Key], unfolded: Signal[Boolean]): Node =
    if shown.children.isEmpty then emptyNode
    else
      ul(
        Classes.of(Class.Tree),
        role := "group",
        Classes.when(unfolded.map(!_), Class.IsHidden),
        shown.children.map(node(_, path))
      )

  private def samples(shown: Histogram.Node, unfolded: Signal[Boolean]): Node =
    if shown.samples.isEmpty then emptyNode
    else
      ul(
        Classes.of(Class.TreeSamples),
        Classes.when(unfolded.map(!_), Class.IsHidden),
        shown.samples.map(sample =>
          li(
            button(
              typ := "button",
              Classes.of(Class.Btn),
              Sidebar.written(sample.title),
              onClick --> (_ => open(WindowKey.Source(sample.citekey)))
            )
          )
        )
      )

  private def articles(allowed: Allowed[Permission.ResearchRead]): HtmlElement =
    given Allowed[Permission.ResearchRead] = allowed
    val size = limit
    Sidebar.listing[Listing.Asked, Listing, Listing.Row, Listing.Count, Slug](
      filter = filter,
      request = Request.of(ArticleOperations, ArticleOperations.ListArticles, transport),
      page = listed => (listed.articles, listed.next),
      first = shown =>
        Listing.Asked(sources = shown.asked(limit = size, offset = None), kind = None, text = None, goal = None),
      next = (shown, offset) =>
        Listing.Asked(
          sources = shown.asked(limit = size, offset = Some(Search.Count.lift.rewrapped(offset))),
          kind = None,
          text = None,
          goal = None
        ),
      total = listed => Sidebar.counted(listed.total),
      noun = Tally.Noun.Article,
      pageRows = pageRows,
      row = articleRow
    )

  private def articleRow(row: Listing.Row): HtmlElement =
    val item = Preview.Item.Article(row.slug)
    val marked = Sidebar.marked(item, Sidebar.written(row.title))
    val tags = row.tags.map(tag => Sidebar.written(tag)).filter(_.nonEmpty)
    val summary = row.summary.map(text => Sidebar.summaryLine(Sidebar.written(text))).filter(_.nonEmpty)
    articleTag(
      Classes.of(Class.Hit, Class.HasActions),
      personal.menu.on(s"Actions: ${Sidebar.written(row.title)}", marked),
      div(Classes.of(Class.RowActions), personal.bookmarkIcon(marked, held)),
      role := "listitem",
      tabIndex := 0,
      shown(item),
      titled(item, Sidebar.written(row.title)),
      div(
        Classes.of(Class.ArticleMeta),
        span(Classes.of(Class.ArticleKind), Sidebar.written(row.kind)),
        span(
          Classes.of(Class.JobState, Class.ReviewState, Sidebar.reviewLook(row.review.state)),
          title := Sidebar.written(row.review.detail),
          Sidebar.capitalised(Sidebar.written(row.review.label))
        ),
        Year.span(start = row.periodStart, end = row.periodEnd) match
          case ""     => emptyNode
          case period => span(period)
      ),
      summary.fold(emptyNode)(text => p(Classes.of(Class.HitSnippet), text)),
      if tags.isEmpty then emptyNode
      else div(Classes.of(Class.ArticleTags), tags.map(tag => span(Classes.of(Class.Chip), tag)))
    )

  private def events(allowed: Allowed[Permission.CatalogueRead]): HtmlElement =
    given Allowed[Permission.CatalogueRead] = allowed
    val size = Some(EventsOperations.Limit.lift.rewrapped(config.pageSize))
    Sidebar.listing[EventsOperations.ListInput, Event.Page, Event.Summary, Event.Page.Offset, Event.Id](
      filter = filter,
      request = Request.of(EventsOperations, EventsOperations.Events, transport),
      page = page => (page.events, page.next),
      first = shown => Sidebar.eventsAsked(shown, limit = size, offset = None),
      next = (shown, offset) =>
        Sidebar.eventsAsked(shown, limit = size, offset = Some(EventsOperations.Offset.lift.rewrapped(offset))),
      total = page => Sidebar.counted(page.total),
      noun = Tally.Noun.Event,
      pageRows = pageRows,
      row = eventRow
    )

  private def shown(item: Preview.Item): Modifier[HtmlElement] =
    Seq(
      Sidebar.activating --> (_ => present(item)),
      onClick.filter(event => !Sidebar.inControl(event)) --> (_ => present(item))
    )

  private def titled(item: Preview.Item, heading: String): HtmlElement =
    a(
      Classes.of(Class.HitTitle),
      href := item.address,
      heading,
      onClick.filter(Route.plain).preventDefault.stopPropagation --> (_ => present(item))
    )

  private def eventRow(event: Event.Summary): HtmlElement =
    val item = Preview.Item.Event(event.id)
    articleTag(
      Classes.of(Class.Hit),
      role := "listitem",
      tabIndex := 0,
      shown(item),
      div(
        Classes.of(Class.HitHead),
        span(Classes.of(Class.Muted), Sidebar.written(event.kind)),
        span(Classes.of(Class.Muted), Year.span(start = event.timeSpan.notBefore, end = event.timeSpan.notAfter))
      ),
      titled(item, Sidebar.written(event.label)),
      p(Classes.of(Class.HitMeta), Sidebar.written(event.historicity)),
      event.description.fold(emptyNode)(text => p(Classes.of(Class.HitSnippet), Sidebar.written(text)))
    )

  private def places(allowed: Allowed[Permission.CatalogueRead]): HtmlElement =
    given Allowed[Permission.CatalogueRead] = allowed
    val size = Some(PlacesOperations.Limit.lift.rewrapped(config.pageSize))
    Sidebar.listing[(Option[PlacesOperations.Query], Option[Year], Option[PlacesOperations.Limit]), Vector[
      Place.Hit
    ], Place.Hit, Place.Id, Place.Id](
      filter = filter,
      request = Request.of(PlacesOperations, PlacesOperations.Search, transport),
      page = hits => (hits, None),
      first = shown => (Sidebar.placesQuery(shown, config.placeSearchLetters), None, size),
      next = (shown, _) => (Sidebar.placesQuery(shown, config.placeSearchLetters), None, None),
      total = hits => Some(hits.size),
      noun = Tally.Noun.Place,
      pageRows = pageRows,
      row = placeRow
    )

  private def placeRow(place: Place.Hit): HtmlElement =
    val item = Preview.Item.Place(place.id)
    articleTag(
      Classes.of(Class.Hit),
      role := "listitem",
      tabIndex := 0,
      shown(item),
      div(
        Classes.of(Class.HitHead),
        span(Classes.of(Class.Muted), Sidebar.written(place.kind)),
        span(Classes.of(Class.Muted), Year.span(start = place.periodStart, end = place.periodEnd))
      ),
      titled(item, Sidebar.written(place.label))
    )

  private def pictures(allowed: Allowed[Permission.MediaRead]): HtmlElement =
    given Allowed[Permission.MediaRead] = allowed
    val size = Some(Picture.Limit.lift.rewrapped(config.pageSize))
    Sidebar
      .listing[(PictureOperations.Filters, PictureOperations.Page), Picture.Page, Picture, Picture.Offset, Asset.Uid](
        filter = filter,
        request = Request.of(PictureOperations, PictureOperations.List, transport),
        page = page => (page.items, page.next),
        first = shown => (Sidebar.picturesAsked(shown), (size, None)),
        next = (shown, offset) => (Sidebar.picturesAsked(shown), (size, Some(offset))),
        total = page => Sidebar.counted(page.total),
        noun = Tally.Noun.Picture,
        pageRows = pageRows,
        row = pictureRow
      )

  private def pictureRow(picture: Picture): HtmlElement =
    articleTag(
      Classes.of(Class.Hit, Class.HitPicture),
      role := "listitem",
      tabIndex := 0,
      Sidebar.activating --> (_ => pictured(picture)),
      onClick --> (_ => pictured(picture)),
      img(
        Classes.of(Class.HitThumb),
        src := Sidebar.written(Picture.Url.thumbnail(picture.uid)),
        alt := picture.caption.fold(Sidebar.written(picture.name))(caption => Sidebar.written(caption))
      ),
      div(
        Classes.of(Class.HitTitle),
        picture.caption.fold(Sidebar.written(picture.name))(caption => Sidebar.written(caption))
      ),
      picture.credit.fold(emptyNode)(credit => p(Classes.of(Class.HitMeta), Sidebar.written(credit)))
    )

object Sidebar:
  def marked(item: Preview.Item, title: String): MyLibrary.Item =
    MyLibrary.Item(
      target = MyLibrary.presented(item),
      page = item.address,
      caption = MyLibrary.present[Target.Title](title).getOrElse(Target.Title("Untitled")),
      byline = None
    )
  enum Tab derives CanEqual:
    case Sources
    case Articles
    case Events
    case Places
    case Pictures

    def key: String = this match
      case Sources  => "sources"
      case Articles => "articles"
      case Events   => "events"
      case Places   => "places"
      case Pictures => "pictures"

    def label: String = this match
      case Sources  => "Sources"
      case Articles => "Articles"
      case Events   => "Events"
      case Places   => "Places"
      case Pictures => "Pictures"

  object Tab:
    def keyed(key: String): Option[Tab] = values.find(_.key == key)

    def presenting(item: Preview.Item): Tab = item match
      case Preview.Item.Source(_)  => Sources
      case Preview.Item.Article(_) => Articles
      case Preview.Item.Place(_)   => Places
      case Preview.Item.Event(_)   => Events

  def pinned(item: Preview.Item): Option[WindowKey] = item match
    case Preview.Item.Source(citekey)                  => Some(WindowKey.Source(citekey))
    case Preview.Item.Article(slug)                    => Some(WindowKey.Article(slug))
    case Preview.Item.Place(_) | Preview.Item.Event(_) => None

  def kind(item: Preview.Item): String = item match
    case Preview.Item.Source(_)  => "source"
    case Preview.Item.Article(_) => "article"
    case Preview.Item.Place(_)   => "place"
    case Preview.Item.Event(_)   => "event"

  final case class Drag(start: Px, width: Px) derives CanEqual:
    def to(pointer: Px): Px = (width + start - pointer).atLeast(Px.of(0))

  final case class Reach(least: Px, most: Px, step: Px, bigStep: Px) derives CanEqual:
    def keyed(current: Px, key: String, shifted: Boolean): Option[Px] =
      val by = if shifted then bigStep else step
      key match
        case "ArrowLeft"  => Some((current + by).clamped(floor = least, ceiling = most))
        case "ArrowRight" => Some((current - by).clamped(floor = least, ceiling = most))
        case "Home"       => Some(least)
        case "End"        => Some(most)
        case _            => None

  def reach(aside: HTMLElement): Option[Reach] =
    for
      least <- MobileChrome.token[Px](aside, Token.SidebarMinW)
      share <- MobileChrome.token[Drawer.Ratio](aside, Token.SidebarMaxShare)
      step <- MobileChrome.token[Px](aside, Token.SidebarStep)
      bigStep <- MobileChrome.token[Px](aside, Token.SidebarBigStep)
    yield Reach(
      least = least,
      most = share.times(Px.of(window.innerWidth.toDouble)).atLeast(least),
      step = step,
      bigStep = bigStep
    )

  def shown(aside: HTMLElement): Px = Px.of(aside.getBoundingClientRect().width)

  def whole(width: Px): String = written(width).toDoubleOption.fold("0")(pixels => Math.round(pixels).toString)

  def placesQuery(shown: Filter, least: UiConfig.Letters): Option[PlacesOperations.Query] =
    shown.words
      .filter(words => written(least).toIntOption.forall(letters => written(words).trim.length >= letters))
      .map(words => PlacesOperations.Query.lift.rewrapped(words))

  def pointer(event: PointerEvent): Px = Px.of(event.clientX)

  def down(event: PointerEvent): Px = Px.of(event.clientY)

  def tall(): Px = Px.of(window.innerHeight.toDouble)

  def sheetClasses(shown: Sheet, live: Option[Px]): Seq[Class] =
    shown.look +: live.map(_ => Class.IsDragging).toSeq

  def stops(element: HTMLElement): Option[Sheet.Stops] =
    MobileChrome
      .token[Px](element, Token.SheetPeek)
      .zip(MobileChrome.token[Px](element, Token.SheetFullGap))
      .map((peek, gap) => Sheet.Stops.of(peek = peek, fullGap = gap, whole = tall()))

  given Paged.Keyed[Search.Hit, Citekey] = _.source.citekey
  given Paged.Keyed[Listing.Row, Slug] = _.slug
  given Paged.Keyed[Event.Summary, Event.Id] = _.id
  given Paged.Keyed[Place.Hit, Place.Id] = _.id
  given Paged.Keyed[Picture, Asset.Uid] = _.uid

  def listing[I, O, A, N, K](
      filter: Signal[Filter],
      request: Request[I, O],
      page: O -> (Vector[A], Option[N]),
      first: Filter -> I,
      next: (Filter, N) -> I,
      total: O -> Option[Int],
      noun: Tally.Noun,
      pageRows: Int,
      row: A => HtmlElement
  )(using keyed: Paged.Keyed[A, K]): HtmlElement =
    val pages = Pages(request, page)
    val all: Var[Option[Int]] = Var(None)
    val tally: Signal[Option[Tally]] =
      all.signal
        .combineWith(pages.rows)
        .map((known, held) =>
          known.map(whole => Tally(shown = held.rows.size, total = whole.max(held.rows.size), noun = noun))
        )
    div(
      Classes.of(Class.Results),
      pages.binders,
      pages.state --> {
        case Loaded.Ready(answer)                                      => all.set(total(answer))
        case Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => all.set(None)
        case Loaded.Idle | Loaded.Loading(_)                           => ()
      },
      filter.map(first).distinct --> (asked => pages.ask(asked)),
      p(
        Classes.bound(pages.state.map(statusClasses)),
        child.text <-- pages.state
          .combineWith(tally, filter)
          .map((loaded, counted, shown) => tallied(loaded, counted, Tally.span(from = shown.from, to = shown.to)))
      ),
      div(
        Classes.of(Class.ResultsList),
        role := "list",
        roving(s".${Class.Hit.name}"),
        children <-- pages.rows.map(_.rows).split(shown => (keyed.key(shown), shown))((_, initial, _) => row(initial))
      ),
      button(
        typ := "button",
        Classes.of(Class.Btn, Class.BtnBlock, Class.More),
        Classes.when(pages.rows.map(_.next.isEmpty), Class.IsHidden),
        disabled <-- pages.state.map(busy),
        child.text <-- pages.state
          .combineWith(tally)
          .map((loaded, counted) =>
            if busy(loaded) then "loading…" else counted.flatMap(_.more(pageRows)).getOrElse("show more")
          ),
        onClick(_.sample(filter)) --> (shown => pages.more(following => next(shown, following)))
      )
    )

  def counted[T](value: T)(using DomValue[T]): Option[Int] = written(value).toIntOption

  def summaryShown: Int = 120

  def summaryLine(markdown: String): String =
    Pick.clipped(
      markdown
        .replaceAll("\\[\\[(?:[^\\]|]*\\|)?([^\\]]+)\\]\\]", "$1")
        .replaceAll("\\*\\*([^*]+)\\*\\*", "$1")
        .replaceAll("\\*([^*]+)\\*", "$1")
        .replaceAll("#+ ", ""),
      summaryShown
    )

  def capitalised(text: String): String = text.take(1).toUpperCase(Locale.ROOT) + text.drop(1)

  def reviewLook(state: Review.State): Class = state match
    case Review.State.Unreviewed => Class.StateUnreviewed
    case Review.State.Queued     => Class.StateQueued
    case Review.State.InReview   => Class.StateInReview
    case Review.State.Passed     => Class.StatePassed
    case Review.State.MajorsOpen => Class.StateMajorsOpen
    case Review.State.Stopped    => Class.StateStopped

  def tallied[O](loaded: Loaded[O], counted: Option[Tally], span: String): String =
    (loaded, counted) match
      case (Loaded.Ready(_) | Loaded.Loading(_), Some(known)) => known.line(Vector(span))
      case _                                                  => line[O](_ => "")(loaded)

  def written[T](value: T)(using dom: DomValue[T]): String = dom.write(value)

  def titlePart(text: String): Option[Search.TitlePart] =
    Option.when(text.trim.nonEmpty)(summon[DomValue[Search.TitlePart]].read(text.trim).toOption).flatten

  def activates(key: String): Boolean = key == "Enter" || key == " "

  def activating: EventProcessor[KeyboardEvent, KeyboardEvent] =
    onKeyDown.filter(event => activates(event.key) && (event.target eq event.currentTarget)).preventDefault

  def stepped(current: Option[Int], size: Int, key: String): Option[Int] =
    if size <= 0 then None
    else
      key match
        case "ArrowDown" => Some(current.fold(0)(at => (at + 1).min(size - 1)))
        case "ArrowUp"   => Some(current.fold(0)(at => (at - 1).max(0)))
        case "Home"      => Some(0)
        case "End"       => Some(size - 1)
        case _           => None

  def unfolding(key: String, open: Boolean): Option[Boolean] = key match
    case "ArrowRight" if !open => Some(true)
    case "ArrowLeft" if open   => Some(false)
    case _                     => None

  def toggled[K](key: K)(held: Set[K]): Set[K] = if held.contains(key) then held - key else held + key

  def fold(openable: Boolean, open: Boolean): String =
    if !openable then "·" else if open then "▾" else "▸"

  def roving(selector: String): Modifier[HtmlElement] =
    inContext(container =>
      onKeyDown --> { event =>
        val items = shownItems(container.ref, selector)
        val current = items.indexWhere(item => item.contains(document.activeElement))
        if current >= 0 || (event.target eq container.ref) then
          stepped(Option.when(current >= 0)(current), items.size, event.key).filter(_ != current).foreach { next =>
            event.preventDefault()
            items(next).focus()
          }
      }
    )

  private def shownItems(container: HTMLElement, selector: String): Vector[HTMLElement] =
    val found = container.querySelectorAll(selector)
    (0 until found.length).toVector.flatMap { index =>
      found(index) match
        case item: HTMLElement if Option(item.closest(s".${Class.IsHidden.name}")).isEmpty => Some(item)
        case _                                                                             => None
    }

  def refused: HtmlElement = p(Classes.of(Class.Status, Class.StatusFailed), "Reading these results is not permitted.")

  def byline(listed: Search.Listed): String =
    val authors = listed.authors.map(author => written(author)).mkString(", ")
    Vector(authors, Year.span(start = listed.periodStart, end = listed.periodEnd)).filter(_.nonEmpty).mkString(" · ")

  def idLabel(listed: Search.Listed): String =
    listed.doi.map(doi => written(doi).trim).filter(_.nonEmpty).getOrElse(written(listed.citekey))

  def meta(listed: Search.Listed): String =
    Vector(
      listed.year.fold("")(year => written(year)),
      StatusBadge.wire(listed.status),
      Year.span(start = listed.periodStart, end = listed.periodEnd)
    ).filter(_.nonEmpty).mkString(" · ")

  def aboutPeriod(reason: String): Boolean = reason.trim.toLowerCase(Locale.ROOT).startsWith("period")

  def matchesShown: Int = 2

  def claimShown: Int = 140

  def inControl(event: MouseEvent): Boolean = event.target match
    case element: Element => Option(element.closest("a, button, input, select, textarea")).isDefined
    case _                => false

  def matched(found: Search.Match): HtmlElement =
    val where = Vector(
      found.periodName.fold("")(name => written(name)),
      Year.span(start = found.periodStart, end = found.periodEnd),
      found.regionName.fold("")(region => written(region))
    ).filter(_.nonEmpty).mkString(" · ")
    li(written(found.claim), if where.isEmpty then emptyNode else span(Classes.of(Class.Muted), s" — $where"))

  def drilled(node: Histogram.Node): Filter => Filter =
    (node.start, node.end, node.placeId) match
      case (_, _, Some(place))            => _.adding(Filter.Chip.Gazetteer(Place.Id.lift.rewrapped(place)))
      case (Some(start), Some(end), None) => _.during(start = Some(start), end = Some(end))
      case _                              => identity

  def eventsAsked(
      shown: Filter,
      limit: Option[EventsOperations.Limit],
      offset: Option[EventsOperations.Offset]
  ): EventsOperations.ListInput =
    (
      shown.words.map(words => EventsOperations.Q.lift.rewrapped(words)),
      shown.chips.collect { case Filter.Chip.Tag(tag) => EventsOperations.Tags.lift.rewrapped(tag) },
      shown.chips.flatMap(_.where).map(place => EventsOperations.Places.lift.rewrapped(place)),
      shown.from,
      shown.to,
      limit,
      offset,
      shown.title.map(title => EventsOperations.Title.lift.rewrapped(title)),
      None,
      None,
      None,
      None,
      None,
      None,
      shown.boxed.flatMap(box => box.area),
      EventsOperations.SourceFacets(
        author = shown.chips.collect { case Filter.Chip.Author(author) =>
          EventsOperations.SourceFacets.Author.lift.rewrapped(author)
        },
        topic = shown.chips.collect { case Filter.Chip.Topic(topic) =>
          EventsOperations.SourceFacets.Topic.lift.rewrapped(topic)
        },
        status = shown.chips.collect { case Filter.Chip.Status(status) =>
          EventsOperations.SourceFacets.Status.lift.rewrapped(status)
        },
        yearFrom = shown.yearFrom,
        yearTo = shown.yearTo,
        minLon = None,
        minLat = None,
        maxLon = None,
        maxLat = None,
        goal = shown.goal.map(EventsOperations.SourceFacets.Goal.lift.rewrapped(_))
      )
    )

  def picturesAsked(shown: Filter): PictureOperations.Filters =
    (
      None,
      None,
      None,
      None,
      shown.words.map(words => Picture.Words.lift.rewrapped(words)),
      shown.title.map(title => Picture.Title.lift.rewrapped(title))
    )

  def busy[O](loaded: Loaded[O]): Boolean = loaded match
    case Loaded.Loading(_)                                                                         => true
    case Loaded.Ready(_) | Loaded.Idle | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => false

  def line[O](count: O => String)(loaded: Loaded[O]): String = loaded match
    case Loaded.Ready(answer)  => count(answer)
    case Loaded.Loading(_)     => "Searching…"
    case Loaded.Idle           => ""
    case Loaded.Unreachable(_) => "The server does not answer."
    case Loaded.Garbled        => "The server's answer could not be read."
    case Loaded.Failed(error)  => problem(error)

  def treeLine(loaded: Loaded[Histogram]): String =
    line[Histogram](histogram => s"${written(histogram.total)} ${written(histogram.unit)} grouped")(loaded)

  def problem(error: Error): String = written(error.problems.head.text)

  def statusClasses[O](loaded: Loaded[O]): Seq[Class] = loaded match
    case Loaded.Ready(_) | Loaded.Idle                             => Seq(Class.Status)
    case Loaded.Loading(_)                                         => Seq(Class.Status, Class.StatusWaiting)
    case Loaded.Unreachable(_) | Loaded.Garbled | Loaded.Failed(_) => Seq(Class.Status, Class.StatusFailed)
