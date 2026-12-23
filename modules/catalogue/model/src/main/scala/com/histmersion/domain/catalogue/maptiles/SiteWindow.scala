package com.histmersion
package domain.catalogue.maptiles

import domain.catalogue.places.Place
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class SiteWindow(from: Option[SiteWindow.Edge], to: Option[SiteWindow.Edge], modernFrom: SiteWindow.Edge):
  private def shownModern: Boolean = to.forall(year => SiteWindow.Edge.rawOf(year) >= SiteWindow.Edge.rawOf(modernFrom))

  private def window: SiteWindow.Span = SiteWindow.Span(start = from, end = to)

  private[catalogue] def includes(
      span: SiteWindow.Span,
      modern: Place.Properties.Modern,
      evidence: Vector[SiteWindow.Span]
  ): Boolean =
    val isModern = modern == Place.Properties.Modern.Present
    val attested = !span.undated || evidence.exists(_.meets(window))
    span.meets(window) && (if shownModern then attested || isModern else !isModern && attested)

object SiteWindow:
  type Edge = Edge.T
  object Edge extends Newtype[Long, Pure]:
    private[catalogue] def rawOf(value: Edge): Long = unwrap(value)

  object Span:
    def of(period: Place.Period): Span =
      Span(start = period.start.map(Edge.lift.carried(_)), end = period.end.map(Edge.lift.carried(_)))

  final case class Span(start: Option[Edge], end: Option[Edge]):
    private[catalogue] def undated: Boolean = start.isEmpty && end.isEmpty

    private[catalogue] def meets(other: Span): Boolean =
      start.forall(low => other.end.forall(high => Edge.rawOf(low) <= Edge.rawOf(high))) &&
        end.forall(high => other.start.forall(low => Edge.rawOf(low) <= Edge.rawOf(high)))
