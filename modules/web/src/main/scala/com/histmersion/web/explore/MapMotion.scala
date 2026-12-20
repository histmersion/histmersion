package com.histmersion
package web.explore

import web.kernel.map.{MapSurface, SystemMotion}

import java.util.Locale

enum MapMotion(val wire: String, val label: String) derives CanEqual:
  case System extends MapMotion("system", "Follow the system")
  case Always extends MapMotion("always", "Always animate")
  case Never extends MapMotion("never", "Never animate")

  def moves(system: SystemMotion): MapSurface.Motion = this match
    case System => if system == SystemMotion.Reduced then MapSurface.Motion.Still else MapSurface.Motion.Animated
    case Always => MapSurface.Motion.Animated
    case Never  => MapSurface.Motion.Still

  def heldBySystem(system: SystemMotion): Boolean = this == System && system == SystemMotion.Reduced

object MapMotion:
  def read(wire: String): Option[MapMotion] = values.find(_.wire == wire.trim.toLowerCase(Locale.ROOT))
