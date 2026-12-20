package com.histmersion
package web.windows

import web.kernel.route.Hashed

final case class UiState(open: Vector[WindowKey]) derives CanEqual:
  def showing(keys: Vector[WindowKey]): UiState = UiState(keys.distinct)

object UiState:
  def none: UiState = UiState(Vector.empty)

  given hashed: Hashed[UiState]:
    def entries(state: UiState): Vector[Hashed.Entry] =
      state.open.distinct.map(key => Hashed.Entry(key = "open", text = key.wire))

    def state(entries: Vector[Hashed.Entry]): UiState =
      UiState(entries.filter(_.key == "open").flatMap(entry => WindowKey.parse(entry.text)).distinct)
