package com.histmersion
package web.windows

import web.explore.{Filter, MapPrefs, PointLayers}
import web.explore.results.Sidebar
import web.kernel.route.Hashed
import web.library.LibraryPage

final case class UiState(
    open: Vector[WindowKey],
    filter: Filter,
    tab: Sidebar.Tab,
    library: LibraryPage.State = LibraryPage.State.empty,
    map: MapPrefs = MapPrefs.none,
    layers: PointLayers = PointLayers.defaults
) derives CanEqual:
  def showing(keys: Vector[WindowKey]): UiState = UiState(keys.distinct, filter, tab, library, map, layers)

  def filtered(change: Filter => Filter): UiState = UiState(open, change(filter).normalised, tab, library, map, layers)

  def choosing(shown: Sidebar.Tab): UiState = UiState(open, filter, shown, library, map, layers)

  def mapped(change: MapPrefs => MapPrefs): UiState = UiState(open, filter, tab, library, change(map), layers)

  def layered(change: PointLayers => PointLayers): UiState = UiState(open, filter, tab, library, map, change(layers))

  def catalogued(change: LibraryPage.State => LibraryPage.State): UiState =
    UiState(open, filter, tab, change(library), map, layers)

object UiState:
  def none: UiState = UiState(Vector.empty, Filter.none, Sidebar.Tab.Sources)

  given hashed: Hashed[UiState]:
    def entries(state: UiState): Vector[Hashed.Entry] =
      summon[Hashed[Filter]].entries(state.filter) ++
        summon[Hashed[LibraryPage.State]].entries(state.library) ++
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
        layers = PointLayers.read(entries),
        library = summon[Hashed[LibraryPage.State]].state(entries)
      )
