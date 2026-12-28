package com.histmersion
package web.shell

import api.kernel.style.Class
import web.explore.SearchDraft
import web.kernel.markup.Classes
import web.widgets.Icon
import web.windows.Desk

import com.raquo.laminar.api.L.*
import org.scalajs.dom.KeyboardEvent

final class TopSearch(draft: SearchDraft, current: Signal[Route], go: Route => Unit):
  def element: HtmlElement =
    div(
      Classes.of(Class.TopSearch),
      role := "search",
      draft.binders,
      svg.svg(
        Classes.drawn(Class.Icon, Class.TopSearchIcon),
        svg.viewBox := Icon.viewBox,
        aria.hidden := true,
        svg.path(svg.d := TopSearch.lens),
        svg.path(svg.d := TopSearch.handle)
      ),
      label(forId := TopSearch.fieldId, Classes.of(Class.SrOnly), "Search everything"),
      input(
        typ := "search",
        idAttr := TopSearch.fieldId,
        Classes.of(Class.Field, Class.TopSearchField),
        placeholder := "Search sources, articles, places, events…",
        draft.typing,
        onKeyDown.filter(_.key == "Enter").preventDefault.compose(_.sample(current)) --> { route =>
          draft.commit()
          TopSearch.jump(route).foreach(go)
        },
        inContext(field =>
          documentEvents(_.onKeyDown).filter(TopSearch.summons) --> { event =>
            event.preventDefault()
            field.ref.focus()
          }
        )
      ),
      span(Classes.of(Class.TopSearchKey), aria.hidden := true, "/")
    )

object TopSearch:
  def fieldId: String = "f-q"

  def lens: String = "M11 4a7 7 0 1 1 0 14 7 7 0 0 1 0-14z"

  def handle: String = "m20 20-4-4"

  def showsResults(route: Route): Boolean = route match
    case Route.Explore | Route.Library(LibrarySection.Sources | LibrarySection.Articles) => true
    case Route.Library(LibrarySection.Upload | LibrarySection.Doi | LibrarySection.Merge) | Route.Research(_) |
        Route.GoalPage(_) | Route.Activity(_) | Route.PlacePage(_) | Route.EventPage(_) | Route.JobPage(_) |
        Route.RunPage(_) | Route.ManagerPage(_) | Route.Settings(_) | Route.Setup =>
      false

  def jump(route: Route): Option[Route] =
    Option.when(!showsResults(route))(Route.Library(LibrarySection.Sources))

  def summons(event: KeyboardEvent): Boolean =
    event.key == "/" && !(event.metaKey || event.ctrlKey || event.altKey) && !event.defaultPrevented &&
      !Desk.typing(event.target)
