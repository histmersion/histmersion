package com.histmersion
package web.library

import api.kernel.operation.Permission
import api.kernel.style.Class
import api.kernel.time.Year
import api.library.search.{Search, SearchOperations}
import api.personal.Target
import api.research.articles.{ArticleOperations, Listing}
import api.settings.instance.UiConfig
import web.explore.Filter
import web.explore.results.Sidebar
import web.graph.GraphPanel
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Request}
import web.kernel.route.HashState
import web.windows.{UiState, WindowKey}

import com.raquo.laminar.api.L.*
import org.scalajs.dom.{Element, EventTarget, HTMLElement, HTMLInputElement, HTMLSelectElement, HTMLTextAreaElement}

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

  def sources(allowed: Allowed[Permission.LibraryRead]): HtmlElement =
    given Allowed[Permission.LibraryRead] = allowed
    val request = Request.of(SearchOperations, SearchOperations.Sources, transport)
    listing[(Search.Asked, Option[Search.Verbose]), Search.Found, Search.Hit, Search.Count](
      request,
      (shown, offset) =>
        (
          shown.asked(limit = Some(Search.Count.lift.rewrapped(config.pageSize)), offset = offset),
          Some(Search.Verbose(literal = false))
        ),
      found => found.hits,
      found => found.next,
      found => s"${LibraryPage.written(found.total)} sources",
      hit => WindowKey.Source(hit.source.citekey),
      hit =>
        Vector(
          LibraryPage.written(hit.source.title),
          Sidebar.byline(hit.source),
          hit.source.year.fold("")(_.reckoned),
          GraphPanel.statusLabel(hit.source.status),
          LibraryLists.period(from = hit.source.periodStart, to = hit.source.periodEnd)
        )
    )

  def articles(allowed: Allowed[Permission.ResearchRead]): HtmlElement =
    given Allowed[Permission.ResearchRead] = allowed
    val request = Request.of(ArticleOperations, ArticleOperations.ListArticles, transport)
    listing[Listing.Asked, Listing, Listing.Row, Listing.Count](
      request,
      (shown, offset) =>
        Listing.Asked(
          shown.asked(
            limit = Some(Search.Count.lift.rewrapped(config.pageSize)),
            offset = offset.map(Search.Count.lift.rewrapped(_))
          ),
          None,
          None,
          None
        ),
      found => found.articles,
      found => found.next,
      found => s"${LibraryPage.written(found.total)} articles",
      row => WindowKey.Article(row.slug),
      row =>
        Vector(
          LibraryPage.written(row.title),
          LibraryPage.written(row.kind),
          "",
          "",
          LibraryLists.period(from = row.periodStart, to = row.periodEnd)
        )
    )

  private def choose(key: Option[WindowKey]): Unit = hash.update(_.catalogued(_.choosing(key)))

  private def listing[I, O, A, N](
      request: Request[I, O],
      input: (Filter, Option[N]) => I,
      rows: O => Vector[A],
      next: O => Option[N],
      total: O => String,
      key: A => WindowKey,
      cells: A => Vector[String]
  ): HtmlElement =
    val cursor: Var[LibraryLists.Cursor[N]] = Var(LibraryLists.Cursor.first)
    val answer: Var[Option[O]] = Var(None)
    val listed = answer.signal.map(_.toVector.flatMap(rows))
    div(
      request.state --> (loaded => answer.set(loaded.shown)),
      changed --> (_ => request.run(input(hash.now().filter.sorted(hash.now().library.order), cursor.now().offset))),
      p(Classes.bound(request.state.map(Sidebar.statusClasses)), child.text <-- request.state.map(Sidebar.line(total))),
      filter --> { shown => cursor.set(LibraryLists.Cursor.first); request.run(input(shown, None)) },
      div(
        Classes.of(Class.Toolbar),
        button(
          Classes.of(Class.Btn),
          "Previous",
          disabled <-- cursor.signal.map(_.previous.isEmpty),
          onClick --> { _ =>
            val before = cursor.now().back
            cursor.set(before)
            request.run(input(hash.now().filter.sorted(hash.now().library.order), before.offset))
          }
        ),
        button(
          Classes.of(Class.Btn),
          "Next",
          disabled <-- request.state.map(_.shown.flatMap(next).isEmpty),
          onClick --> { _ =>
            answer.now().flatMap(next).foreach { offset =>
              val after = cursor.now().forward(offset)
              cursor.set(after)
              request.run(input(hash.now().filter.sorted(hash.now().library.order), after.offset))
            }
          }
        )
      ),
      div(
        Classes.of(Class.LibraryTableWrap),
        tabIndex := 0,
        onKeyDown --> { event =>
          LibraryPage.keyed(event.key).filter(_ => !LibraryLists.editing(event.target)).foreach { step =>
            event.preventDefault()
            choose(LibraryPage.moved(answer.now().toVector.flatMap(rows).map(key), hash.now().library.item, step))
          }
        },
        table(
          Classes.of(Class.LibraryTable),
          thead(
            tr(Vector("Title", "Authors / kind", "Year", "Status", "Period", "Actions").map(heading => th(heading)))
          ),
          tbody(children <-- listed.split(row => (key(row), row)) { (_, row, _) =>
            val item = key(row)
            tr(
              Classes.of(Class.LibraryRow),
              Classes.when(selected.map(_.contains(item)), Class.IsChosen),
              aria.selected <-- selected.map(_.contains(item)),
              onClick --> (_ => choose(Some(item))),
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
              cells(row).zipWithIndex.map { (cell, index) =>
                if index == 0 then td(button(Classes.of(Class.Btn), cell, onClick --> (_ => choose(Some(item)))))
                else td(cell)
              },
              td(
                personal.actions(
                  item,
                  MyLibrary
                    .present[Target.Title](cells(row).headOption.getOrElse(item.title))
                    .getOrElse(Target.Title("Item")),
                  held,
                  byline = cells(row).drop(1).headOption.flatMap(MyLibrary.present[MyLibrary.Byline])
                )
              )
            )
          })
        )
      )
    )

object LibraryLists:
  def editing(target: EventTarget): Boolean = target match
    case _: HTMLInputElement | _: HTMLSelectElement | _: HTMLTextAreaElement => true
    case element: Element => Option(element.closest("details")).isDefined
    case _                => false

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

  def period(from: Option[Year], to: Option[Year]): String =
    Vector(from.map(_.reckoned), to.map(_.reckoned)).flatten.mkString("–")
