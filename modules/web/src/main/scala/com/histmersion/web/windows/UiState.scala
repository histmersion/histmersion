package com.histmersion
package web.windows

import web.explore.Filter
import web.explore.results.Sidebar
import web.kernel.route.Hashed

final case class UiState(open: Vector[WindowKey], filter: Filter, tab: Sidebar.Tab) derives CanEqual:
  def showing(keys: Vector[WindowKey]): UiState = UiState(keys.distinct, filter, tab)

  def filtered(change: Filter => Filter): UiState = UiState(open, change(filter).normalised, tab)

  def choosing(shown: Sidebar.Tab): UiState = UiState(open, filter, shown)

object UiState:
  def none: UiState = UiState(Vector.empty, Filter.none, Sidebar.Tab.Sources)

  given hashed: Hashed[UiState]:
    def entries(state: UiState): Vector[Hashed.Entry] =
      summon[Hashed[Filter]].entries(state.filter) ++
        Option.when(state.tab != Sidebar.Tab.Sources)(Hashed.Entry(key = "tab", text = state.tab.key)).toVector ++
        state.open.distinct.map(key => Hashed.Entry(key = "open", text = key.wire))

    def state(entries: Vector[Hashed.Entry]): UiState =
      UiState(
        open = entries.filter(_.key == "open").flatMap(entry => WindowKey.parse(entry.text)).distinct,
        filter = summon[Hashed[Filter]].state(entries),
        tab = entries
          .filter(_.key == "tab")
          .flatMap(entry => Sidebar.Tab.keyed(entry.text))
          .lastOption
          .getOrElse(Sidebar.Tab.Sources)
      )
