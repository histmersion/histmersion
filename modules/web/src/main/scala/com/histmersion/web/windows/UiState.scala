package com.histmersion
package web.windows

import web.explore.{MapPrefs, PointLayers}
import web.kernel.route.Hashed

final case class UiState(open: Vector[WindowKey], map: MapPrefs, layers: PointLayers = PointLayers.defaults)
    derives CanEqual:
  def showing(keys: Vector[WindowKey]): UiState = UiState(keys.distinct, map, layers)

  def mapped(change: MapPrefs => MapPrefs): UiState = UiState(open, change(map), layers)

  def layered(change: PointLayers => PointLayers): UiState = UiState(open, map, change(layers))

object UiState:
  def none: UiState = UiState(Vector.empty, MapPrefs.none)

  given hashed: Hashed[UiState]:
    def entries(state: UiState): Vector[Hashed.Entry] =
      state.open.distinct.map(key => Hashed.Entry(key = "open", text = key.wire)) ++ MapPrefs.entries(
        state.map
      ) ++ PointLayers.entries(state.layers)

    def state(entries: Vector[Hashed.Entry]): UiState =
      UiState(
        entries.filter(_.key == "open").flatMap(entry => WindowKey.parse(entry.text)).distinct,
        MapPrefs.read(entries),
        PointLayers.read(entries)
      )
