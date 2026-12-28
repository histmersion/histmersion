package com.histmersion
package web.library

import api.kernel.operation.Permission
import api.kernel.style.{Class, Token}
import api.library.search.{Search, SearchOperations}
import api.library.sources.Source
import api.personal.Target
import api.research.articles.{ArticleOperations, Listing}
import api.settings.instance.UiConfig
import web.explore.Filter
import web.explore.results.Sidebar
import web.graph.GraphPanel
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.kernel.route.HashState
import web.windows.{UiState, WindowKey}

import com.raquo.laminar.api.L.*
import org.scalajs.dom.{
  window,
  Element,
  EventTarget,
  HTMLElement,
  HTMLInputElement,
  HTMLSelectElement,
  HTMLTextAreaElement,
  MouseEvent
}

final class LibraryLists(
    hash: HashState[UiState],
    transport: Fetcher,
    config: UiConfig,
    personal: MyLibrary^,
    held: Entitlements,
    changed: EventStream[Unit]
):
  private val filter: Signal[Filter] = hash.current.map(state => state.filter.sorted(state.library.order)).distinct
  private val selected: Signal[Option[WindowKey]] = hash.current.map(_.library.item).distinct
  private val shownRows: Var[Vector[TableRow]] = Var(Vector.empty)

  def row(key: WindowKey): Option[TableRow] = shownRows.now().find(_.key == key)
  private def pageSize: Search.Count =
    ReadingPane
      .limit[ListRange.Position](Token.LibraryPage)
      .fold(Search.Count.lift.rewrapped(config.pageSize))(Search.Count.lift.rewrapped(_))

  def sources(allowed: Allowed[Permission.LibraryRead], sort: HtmlElement): HtmlElement =
    given Allowed[Permission.LibraryRead] = allowed
    val request = Request.of(SearchOperations, SearchOperations.Sources, transport)
    listing[(Search.Asked, Option[Search.Verbose]), Search.Found, Search.Hit, Search.Count](
      request,
      (shown, offset) => (shown.asked(limit = Some(pageSize), offset = offset), Some(Search.Verbose(literal = false))),
      LibraryLists.Shape(
        rows = _.hits,
        next = _.next,
        range = found =>
          ListRange(
            offset = ListRange.Position.lift.rewrapped(found.offset),
            shown = found.hits.size,
            total = ListRange.Position.lift.rewrapped(found.total)
          ),
        row = TableRow.of
      ),
      LibraryLists.Noun.Sources,
      sort
    )

  def articles(allowed: Allowed[Permission.ResearchRead]): HtmlElement =
    given Allowed[Permission.ResearchRead] = allowed
    val request = Request.of(ArticleOperations, ArticleOperations.ListArticles, transport)
    listing[Listing.Asked, Listing, Listing.Row, Listing.Count](
      request,
      (shown, offset) =>
        Listing.Asked(
          shown.asked(limit = Some(pageSize), offset = offset.map(Search.Count.lift.rewrapped(_))),
          None,
          None,
          None
        ),
      LibraryLists.Shape(
        rows = _.articles,
        next = _.next,
        range = found =>
          ListRange(
            offset = ListRange.Position.lift.rewrapped(found.offset),
            shown = found.articles.size,
            total = ListRange.Position.lift.rewrapped(found.total)
          ),
        row = TableRow.of
      ),
      LibraryLists.Noun.Articles,
      span(Classes.of(Class.LibraryOrder, Class.Muted), "By kind, then title")
    )

  def counts(tally: LibraryLists.Tally): HtmlElement =
    val one = Search.Count.lift.rewrapped(ListRange.Position.of(1))
    div(
      held.allowed[Permission.LibraryRead].fold(emptyNode) { allowed =>
        given Allowed[Permission.LibraryRead] = allowed
        val request = Request.of(SearchOperations, SearchOperations.Sources, transport)
        val whole = Request.of(SearchOperations, SearchOperations.Sources, transport)
        div(
          request.state --> {
            case Loaded.Ready(found) => tally.sources.set(Some(ListRange.Position.lift.rewrapped(found.total)))
            case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
          },
          whole.state --> {
            case Loaded.Ready(found) => tally.allSources.set(Some(ListRange.Position.lift.rewrapped(found.total)))
            case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
          },
          filter --> (shown => request.run((shown.asked(limit = Some(one), offset = None), None))),
          onMountCallback(_ => whole.run((Filter.none.asked(limit = Some(one), offset = None), None)))
        )
      },
      held.allowed[Permission.ResearchRead].fold(emptyNode) { allowed =>
        given Allowed[Permission.ResearchRead] = allowed
        val request = Request.of(ArticleOperations, ArticleOperations.ListArticles, transport)
        val whole = Request.of(ArticleOperations, ArticleOperations.ListArticles, transport)
        div(
          request.state --> {
            case Loaded.Ready(found) => tally.articles.set(Some(ListRange.Position.lift.rewrapped(found.total)))
            case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
          },
          whole.state --> {
            case Loaded.Ready(found) => tally.allArticles.set(Some(ListRange.Position.lift.rewrapped(found.total)))
            case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => ()
          },
          filter --> (shown =>
            request.run(Listing.Asked(shown.asked(limit = Some(one), offset = None), None, None, None))
          ),
          onMountCallback(_ =>
            whole.run(Listing.Asked(Filter.none.asked(limit = Some(one), offset = None), None, None, None))
          )
        )
      }
    )

  private def choose(key: Option[WindowKey]): Unit = hash.update(_.catalogued(_.choosing(key)))

  private def listing[I, O, A, N](
      request: Request[I, O],
      input: (Filter, Option[N]) => I,
      shape: LibraryLists.Shape[O, A, N],
      noun: LibraryLists.Noun,
      order: HtmlElement
  ): HtmlElement =
    val cursor: Var[LibraryLists.Cursor[N]] = Var(LibraryLists.Cursor.first)
    val answer: Var[Option[O]] = Var(None)
    val listed: Signal[Vector[TableRow]] = answer.signal.map(_.toVector.flatMap(shape.rows).map(shape.row))
    def current: Filter = hash.now().filter.sorted(hash.now().library.order)
    div(
      Classes.of(Class.LibraryEverything),
      request.state --> (loaded => answer.set(loaded.shown)),
      listed --> shownRows.set,
      changed --> (_ => request.run(input(current, cursor.now().offset))),
      filter --> { shown => cursor.set(LibraryLists.Cursor.first); request.run(input(shown, None)) },
      div(
        Classes.of(Class.LibraryToolbar, Class.Toolbar),
        span(
          Classes.of(Class.LibraryRange),
          role := "status",
          child.text <-- answer.signal.map(_.fold("Loading…")(found => shape.range(found).line(noun.word)))
        ),
        order,
        div(
          Classes.of(Class.BtnGroup, Class.LibraryPager),
          role := "group",
          aria.label := "Pages",
          button(
            typ := "button",
            Classes.of(Class.Btn),
            "‹ Previous",
            disabled <-- cursor.signal.map(_.previous.isEmpty),
            onClick --> { _ =>
              val before = cursor.now().back
              cursor.set(before)
              request.run(input(current, before.offset))
            }
          ),
          button(
            typ := "button",
            Classes.of(Class.Btn),
            "Next ›",
            disabled <-- answer.signal.map(_.flatMap(shape.next).isEmpty),
            onClick --> { _ =>
              answer.now().flatMap(shape.next).foreach { offset =>
                val after = cursor.now().forward(offset)
                cursor.set(after)
                request.run(input(current, after.offset))
              }
            }
          )
        )
      ),
      child.maybe <-- request.state.map {
        case Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) =>
          Some(
            p(
              Classes.bound(request.state.map(Sidebar.statusClasses)),
              child.text <-- request.state.map(Sidebar.line[O](_ => ""))
            )
          )
        case Loaded.Idle | Loaded.Loading(_) | Loaded.Ready(_) => None
      },
      div(
        Classes.of(Class.LibraryTableWrap),
        onKeyDown --> { event =>
          LibraryPage.keyed(event.key).filter(_ => !LibraryLists.editing(event.target)).foreach { step =>
            event.preventDefault()
            val keys = answer.now().toVector.flatMap(shape.rows).map(row => shape.row(row).key)
            val moved = LibraryPage.moved(keys, hash.now().library.item, step)
            choose(moved)
            moved.foreach(key => LibraryLists.focus(event.currentTarget, key))
          }
          if event.key == "Enter" && !event.altKey && !event.metaKey && !event.ctrlKey && !event.shiftKey then
            LibraryLists.titleLink(event.target).foreach { link =>
              event.preventDefault()
              window.location.assign(link.getAttribute("href"))
            }
        },
        table(
          Classes.of(Class.LibraryTable),
          aria.label := noun.title,
          thead(
            tr(
              th("Title"),
              if noun == LibraryLists.Noun.Sources then th(Classes.of(Class.ColYear), "Year") else emptyNode,
              th(Classes.of(Class.ColStatus), if noun == LibraryLists.Noun.Sources then "Status" else "Kind"),
              th(Classes.of(Class.ColPeriod), "Period")
            )
          ),
          tbody(children <-- listed.split(_.key)((_, row, _) => line(row, noun)))
        )
      ),
      child.maybe <-- answer.signal.map(found =>
        Option.when(found.exists(shape.rows(_).isEmpty))(
          p(
            Classes.of(Class.LibraryEmpty, Class.Muted),
            noun match
              case LibraryLists.Noun.Sources  => "No source matches the filters."
              case LibraryLists.Noun.Articles => "No article cites the sources the filters select."
          )
        )
      )
    )

  private def line(row: TableRow, noun: LibraryLists.Noun): HtmlElement =
    val chosen = selected.map(_.contains(row.key))
    tr(
      Classes.of(Class.LibRow),
      Classes.when(chosen, Class.IsChosen),
      dataAttr("key") := row.key.wire,
      onClick --> { event =>
        if LibraryLists.plain(event) && !LibraryLists.onLink(event.target) then choose(Some(row.key))
      },
      inContext(element =>
        Seq(
          onContextMenu --> { event =>
            event.preventDefault()
            LibraryLists.menu(element.ref)
          },
          onKeyDown --> { event =>
            if event.key == "ContextMenu" || (event.key == "F10" && event.shiftKey) then
              event.preventDefault()
              event.stopPropagation()
              LibraryLists.menu(element.ref)
          }
        )
      ),
      td(
        Classes.of(Class.ColTitle),
        a(
          Classes.of(Class.LibTitle),
          href := row.page,
          child.maybe <-- personal
            .unread(row.target)
            .map(unread =>
              Option.when(unread)(
                span(Classes.of(Class.UnreadDot), title := "Not read yet", aria.label := "Not read yet")
              )
            ),
          row.title,
          aria.current <-- chosen.map(if _ then "true" else "false"),
          onClick --> { event =>
            if LibraryLists.plain(event) then
              event.preventDefault()
              choose(Some(row.key))
          }
        ),
        Option.when(row.byline.nonEmpty)(div(Classes.of(Class.LibByline), row.byline)),
        span(
          Classes.of(Class.LibRowMenu),
          personal.actions(
            row.key,
            MyLibrary.present[Target.Title](row.title).getOrElse(Target.Title("Item")),
            held,
            byline = MyLibrary.present[MyLibrary.Byline](row.byline)
          )
        )
      ),
      if noun == LibraryLists.Noun.Sources then td(Classes.of(Class.ColYear), row.year) else emptyNode,
      td(
        Classes.of(Class.ColStatus),
        row.status.fold(span(Classes.of(Class.LibKind), row.kind))(LibraryLists.statusBadge)
      ),
      td(Classes.of(Class.ColPeriod, Class.LibPeriod), row.period)
    )

object LibraryLists:
  enum Noun(val word: String, val title: String) derives CanEqual:
    case Sources extends Noun("sources", "Sources")
    case Articles extends Noun("articles", "Articles")

  final case class Shape[O, A, N](
      rows: O => Vector[A],
      next: O => Option[N],
      range: O => ListRange,
      row: A => TableRow
  )

  final class Tally:
    val sources: Var[Option[ListRange.Position]] = Var(None)
    val articles: Var[Option[ListRange.Position]] = Var(None)
    val allSources: Var[Option[ListRange.Position]] = Var(None)
    val allArticles: Var[Option[ListRange.Position]] = Var(None)

    def everything: Signal[Option[ListRange.Position]] =
      allSources.signal.combineWith(allArticles.signal).map { (sources, articles) =>
        sources.zip(articles).map(ListRange.Position.sum)
      }

  def statusBadge(status: Source.Status): HtmlElement =
    span(
      Classes.of(Class.StatusBadge, statusClass(status)),
      title := s"Status: ${statusLabel(status)}",
      statusLabel(status)
    )

  def statusLabel(status: Source.Status): String = GraphPanel.statusLabel(status)

  def statusClass(status: Source.Status): Class = status match
    case Source.Status.Unassessed   => Class.StUnassessed
    case Source.Status.Foundational => Class.StFoundational
    case Source.Status.Current      => Class.StCurrent
    case Source.Status.Contested    => Class.StContested
    case Source.Status.Superseded   => Class.StSuperseded
    case Source.Status.Debunked     => Class.StDebunked
    case Source.Status.Retracted    => Class.StRetracted

  def editing(target: EventTarget): Boolean = target match
    case _: HTMLInputElement | _: HTMLSelectElement | _: HTMLTextAreaElement => true
    case element: Element => Option(element.closest("details")).isDefined
    case _                => false

  def plain(event: MouseEvent): Boolean =
    event.button == 0 && !event.metaKey && !event.ctrlKey && !event.shiftKey && !event.altKey

  private def onLink(target: EventTarget): Boolean = target match
    case element: Element => Option(element.closest("a, button, details")).isDefined
    case _                => false

  private def titleLink(target: EventTarget): Option[Element] = target match
    case element: Element => Option(element.closest("a.lib-title"))
    case _                => None

  private def focus(wrap: EventTarget, key: WindowKey): Unit = wrap match
    case element: Element =>
      Option(element.querySelector(s"""tr[data-key="${key.wire}"] a.lib-title""")).foreach {
        case link: HTMLElement => link.focus()
        case _                 => ()
      }
    case _ => ()

  private def menu(row: Element): Unit = Option(row.querySelector("details")).foreach { menu =>
    menu.setAttribute("open", "")
    Option(menu.querySelector("summary")).foreach {
      case element: HTMLElement => element.focus()
      case _                    => ()
    }
  }

  final case class Cursor[N](offset: Option[N], previous: Vector[Option[N]]) derives CanEqual:
    def forward(next: N): Cursor[N] = Cursor(Some(next), previous :+ offset)
    def back: Cursor[N] = previous.lastOption.fold(this)(offset => Cursor(offset, previous.dropRight(1)))

  object Cursor:
    def first[N]: Cursor[N] = Cursor(None, Vector.empty)
