package com.histmersion
package web.windows

import web.explore.MapPrefs
import web.kernel.route.Hashed

final case class UiState(open: Vector[WindowKey], map: MapPrefs) derives CanEqual:
  def showing(keys: Vector[WindowKey]): UiState = UiState(keys.distinct, map)

  def mapped(change: MapPrefs => MapPrefs): UiState = UiState(open, change(map))

object UiState:
  def none: UiState = UiState(Vector.empty, MapPrefs.none)

  given hashed: Hashed[UiState]:
    def entries(state: UiState): Vector[Hashed.Entry] =
      state.open.distinct.map(key => Hashed.Entry(key = "open", text = key.wire)) ++ MapPrefs.entries(state.map)

    def state(entries: Vector[Hashed.Entry]): UiState =
      UiState(
        entries.filter(_.key == "open").flatMap(entry => WindowKey.parse(entry.text)).distinct,
        MapPrefs.read(entries)
      )
