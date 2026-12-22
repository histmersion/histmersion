package com.histmersion
package web.layout

import api.kernel.style.Class
import kernel.Newtype
import web.windows.{Desk, Px}

import io.github.iltotore.iron.constraint.any.Pure

enum Drawer derives CanEqual:
  case Filters, MapTools

  def edge: Drawer.Edge = this match
    case Drawer.Filters  => Drawer.Edge.Left
    case Drawer.MapTools => Drawer.Edge.Right

  def title: String = this match
    case Drawer.Filters  => "Filters"
    case Drawer.MapTools => "Map and layers"

  def look: Class = this match
    case Drawer.Filters  => Class.DrawerFilters
    case Drawer.MapTools => Class.DrawerMaptools

object Drawer:
  enum Edge derives CanEqual:
    case Left, Right

    def look: Class = this match
      case Edge.Left  => Class.EdgeLeft
      case Edge.Right => Class.EdgeRight

    def opens(travel: Travel, swipe: Swipe): Boolean = swipe.sideways(travel) && inward(travel)

    def closes(travel: Travel, swipe: Swipe): Boolean = swipe.sideways(travel) && !inward(travel)

    private def inward(travel: Travel): Boolean = this match
      case Edge.Left  => travel.across.rightward
      case Edge.Right => !travel.across.rightward

  final case class Travel(across: Px, along: Px) derives CanEqual

  type Ratio = Ratio.T

  object Ratio extends Newtype[Double, Pure]:
    extension (ratio: Ratio) def times(along: Px): Px = along.scaled(unwrap(ratio))

  final case class Swipe(least: Px, ratio: Ratio) derives CanEqual:
    def sideways(travel: Travel): Boolean =
      least <= travel.across.magnitude && !(travel.across.magnitude <= ratio.times(travel.along.magnitude))

  type PointerId = PointerId.T

  object PointerId extends Newtype[Double, Pure]:
    def of(id: Double): PointerId = carry(id)

  final case class Gesture(pointer: PointerId, from: Desk.Pointer) derives CanEqual:
    def travel(to: Desk.Pointer): Travel = Travel(across = to.x - from.x, along = to.y - from.y)

    def same(other: PointerId): Boolean = pointer == other
