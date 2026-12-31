package com.histmersion
package web.explore

import api.kernel.operation.Permission
import api.kernel.style.Class
import api.settings.instance.{InstanceOperations, UiConfig}
import web.explore.results.Sidebar
import web.explore.timeline.{Interval, Timeline}
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.kernel.route.HashState
import web.layout.{Drawer, MobileChrome}
import web.library.MyLibrary
import web.windows.{UiState, WindowKey}

import com.raquo.laminar.api.L.*

import java.time.Clock

final class Explore(
    hash: HashState[UiState],
    open: WindowKey => Unit,
    transport: Fetcher,
    map: ExplorePage,
    chrome: MobileChrome,
    clock: Clock
):
  private val personal = MyLibrary(hash, _ => (), () => (), transport, clock)

  private val config: Request[Unit, UiConfig] =
    Request.bootstrap(InstanceOperations, InstanceOperations.Config, transport)

  private val filter: Signal[Filter] = hash.current.map(_.filter).distinct

  val filtersFolded: Var[Boolean] = Var(false)

  private val savedViews: SavedViews = SavedViews(hash, transport)

  def filters(
      held: Entitlements,
      settings: UiConfig,
      top: Modifier[HtmlElement],
      foot: Modifier[HtmlElement]
  ): HtmlElement =
    val draft = SearchDraft(filter, refine, Delay.configured(settings.debounce.searchMs))
    div(
      Classes.of(Class.FilterHost),
      draft.binders,
      FiltersPanel(held, transport, settings, draft, filtersFolded).element(top = top, foot = foot)
    )

  private def refine(change: Filter => Filter): Unit = hash.update(_.filtered(change))

  def element(held: Entitlements): HtmlElement =
    div(
      Classes.of(Class.Explore),
      child <-- config.state.map(Explore.ready).distinct.map {
        case Some(settings) => laidOut(held)(settings)
        case None           => waiting
      },
      onMountCallback(_ => config.run(()))
    )

  private def waiting: HtmlElement =
    p(
      Classes.bound(config.state.map(Sidebar.statusClasses)),
      child.text <-- config.state.map(Explore.settingsLine)
    )

  private def laidOut(held: Entitlements)(settings: UiConfig): HtmlElement =
    val draft = SearchDraft(filter, refine, Delay.configured(settings.debounce.searchMs))
    val limits = Interval.Limits.configured(settings.time)
    div(
      Classes.of(Class.ExploreGrid),
      draft.binders,
      chrome.binders,
      chrome.bar(
        draft.field(Class.MbSearch),
        filter.map(shown => Timeline.label(Timeline.shownIn(settings, limits)(shown))),
        filter.map(_.chips.size)
      ),
      chrome.holding(
        Drawer.Filters,
        FiltersPanel(held, transport, settings, draft, filtersFolded)
          .element(top = emptyMod, foot = savedViews.element(held))
      ),
      map.element(Val(held)),
      personal.binders(held),
      personal.menu.element,
      Sidebar(
        hash,
        open,
        held,
        transport,
        settings,
        map.picturing,
        map.picked,
        map.zooming.writer.onNext,
        map.activating.writer.onNext,
        personal
      ).element,
      held.allowed[Permission.LibraryRead].fold(emptyNode) { allowed =>
        given Allowed[Permission.LibraryRead] = allowed
        Timeline(filter.map(_.asking).distinct, refine, transport, settings, held, map.playhead).element
      },
      chrome.scrim,
      chrome.edges
    )

object Explore:
  def ready(loaded: Loaded[UiConfig]): Option[UiConfig] = loaded match
    case Loaded.Ready(settings)                                                                      => Some(settings)
    case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => None

  def settingsLine(loaded: Loaded[UiConfig]): String = loaded match
    case Loaded.Idle | Loaded.Loading(_)                           => "Reading the page's settings…"
    case Loaded.Ready(_)                                           => ""
    case Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => Sidebar.line[UiConfig](_ => "")(loaded)
