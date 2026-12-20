package com.histmersion
package web.explore

import api.kernel.operation.Permission
import api.kernel.style.Class
import api.settings.instance.{InstanceOperations, UiConfig}
import web.explore.results.Sidebar
import web.explore.timeline.Timeline
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Loaded, Request}
import web.kernel.route.HashState
import web.windows.{UiState, WindowKey}

import com.raquo.laminar.api.L.*

final class Explore(hash: HashState[UiState], open: WindowKey => Unit, transport: Fetcher):
  private val config: Request[Unit, UiConfig] =
    Request.bootstrap(InstanceOperations, InstanceOperations.Config, transport)

  private val filter: Signal[Filter] = hash.current.map(_.filter).distinct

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
    div(
      Classes.of(Class.ExploreGrid),
      QueryBar(filter, refine, held, transport, settings).element,
      div(Classes.of(Class.ExploreMap), aria.label := "Map"),
      Sidebar(hash, open, held, transport, settings).element,
      held.allowed[Permission.LibraryRead].fold(emptyNode) { allowed =>
        given Allowed[Permission.LibraryRead] = allowed
        Timeline(filter, refine, transport, settings).element
      }
    )

object Explore:
  def ready(loaded: Loaded[UiConfig]): Option[UiConfig] = loaded match
    case Loaded.Ready(settings)                                                                      => Some(settings)
    case Loaded.Idle | Loaded.Loading(_) | Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => None

  def settingsLine(loaded: Loaded[UiConfig]): String = loaded match
    case Loaded.Idle | Loaded.Loading(_)                           => "Reading the page's settings…"
    case Loaded.Ready(_)                                           => ""
    case Loaded.Failed(_) | Loaded.Garbled | Loaded.Unreachable(_) => Sidebar.line[UiConfig](_ => "")(loaded)
