package com.histmersion
package web.kernel.map

import com.raquo.laminar.api.L.{Signal, Var}
import org.scalajs.dom.{window, Event}

enum SystemMotion derives CanEqual:
  case Reduced, Full

object SystemMotion:
  private val query: String = "(prefers-reduced-motion: reduce)"

  private def of(reduced: Boolean): SystemMotion = if reduced then Reduced else Full

  def watched: Signal[SystemMotion] =
    val asked = window.matchMedia(query)
    val held = Var(of(asked.matches))
    asked.addEventListener("change", (_: Event) => held.set(of(asked.matches)))
    held.signal
