package com.histmersion
package web.windows

import web.explore.{Filter, MapPrefs, PointLayers}
import web.explore.results.Sidebar
import web.kernel.route.Hashed

final case class UiState(
    open: Vector[WindowKey],
    filter: Filter,
    tab: Sidebar.Tab,
    map: MapPrefs = MapPrefs.none,
    layers: PointLayers = PointLayers.defaults
) derives CanEqual:
  def showing(keys: Vector[WindowKey]): UiState = UiState(keys.distinct, filter, tab, map, layers)

  def filtered(change: Filter => Filter): UiState = UiState(open, change(filter).normalised, tab, map, layers)

  def choosing(shown: Sidebar.Tab): UiState = UiState(open, filter, shown, map, layers)

  def mapped(change: MapPrefs => MapPrefs): UiState = UiState(open, filter, tab, change(map), layers)

  def layered(change: PointLayers => PointLayers): UiState = UiState(open, filter, tab, map, change(layers))

object UiState:
  def none: UiState = UiState(Vector.empty, Filter.none, Sidebar.Tab.Sources)

  given hashed: Hashed[UiState]:
    def entries(state: UiState): Vector[Hashed.Entry] =
      summon[Hashed[Filter]].entries(state.filter) ++
        Option.when(state.tab != Sidebar.Tab.Sources)(Hashed.Entry(key = "tab", text = state.tab.key)).toVector ++
        state.open.distinct.map(key => Hashed.Entry(key = "open", text = key.wire)) ++
        MapPrefs.entries(state.map) ++ PointLayers.entries(state.layers)

    def state(entries: Vector[Hashed.Entry]): UiState =
      UiState(
        open = entries.filter(_.key == "open").flatMap(entry => WindowKey.parse(entry.text)).distinct,
        filter = summon[Hashed[Filter]].state(entries),
        tab = entries
          .filter(_.key == "tab")
          .flatMap(entry => Sidebar.Tab.keyed(entry.text))
          .lastOption
          .getOrElse(Sidebar.Tab.Sources),
        map = MapPrefs.read(entries),
        layers = PointLayers.read(entries)
      )
