package com.histmersion.domain.personal

import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.geo.LatLon
import com.histmersion.domain.kernel.time.Period
import com.histmersion.kernel.Newtype
import com.histmersion.util.identity.Record
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Interval

enum Target derives CanEqual:
  case Item(kind: Target.Kind, key: Target.Key, uid: Option[Id[Record]])
  case Point(at: LatLon, zoom: Option[Target.Zoom], period: Option[Period])
  case View(state: Option[Target.State], at: Option[LatLon], zoom: Option[Target.Zoom], period: Option[Period])
  case Span(period: Period)

object Target:
  def item(target: Target): Option[Item] = target match
    case Item(kind, key, uid)                        => Some(Item(kind, key, uid))
    case Point(_, _, _) | View(_, _, _, _) | Span(_) => None

  enum Kind derives CanEqual:
    case Source, Article, Event, Place, Picture, Goal

  enum Shape derives CanEqual:
    case Item(kind: Kind)
    case Point, View, Span

  def shape(target: Target): Shape = target match
    case Item(kind, _, _) => Shape.Item(kind)
    case Point(_, _, _)   => Shape.Point
    case View(_, _, _, _) => Shape.View
    case Span(_)          => Shape.Span

  type Key = Key.T
  object Key extends Newtype[String, Pure]

  type Zoom = Zoom.T
  object Zoom extends Newtype[Double, Interval.Closed[0.0, 24.0]]

  type State = State.T
  object State extends Newtype[String, Pure]

  type Label = Label.T
  object Label extends Newtype[String, Pure]
