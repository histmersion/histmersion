package com.histmersion
package server

import server.BodyCap.Segment

import sttp.shared.Identity
import sttp.tapir.AnyEndpoint
import sttp.tapir.server.ServerEndpoint

import scala.annotation.tailrec

final case class RouteShape(segments: Vector[Segment]) derives CanEqual

object RouteShape:
  def of(endpoint: AnyEndpoint): RouteShape =
    val template = endpoint.showPathTemplate(
      showPathParam = (_, _) => Segment.capturedOne,
      showQueryParam = None,
      showNoPathAs = "",
      showPathsAs = Some(Segment.capturedRest),
      showQueryParamsAs = None
    )
    RouteShape(BodyCap.Route.segments(template).map(Segment.of))

  def specificFirst(endpoints: Vector[ServerEndpoint[Any, Identity]]): Vector[ServerEndpoint[Any, Identity]] =
    endpoints.sortBy(served => of(served.endpoint))

  given Ordering[RouteShape] = (one, other) => compared(left = one.segments.toList, right = other.segments.toList)

  private def rank(segment: Segment): Int = segment match
    case Segment.Fixed(_) => 0
    case Segment.One      => 1
    case Segment.Rest     => 2

  @tailrec
  private def compared(left: List[Segment], right: List[Segment]): Int = (left, right) match
    case (Nil, Nil)                                                 => 0
    case (Nil, _ :: _)                                              => -1
    case (_ :: _, Nil)                                              => 1
    case (Segment.Fixed(one) :: more, Segment.Fixed(other) :: rest) =>
      val byText = one.compareTo(other)
      if byText == 0 then compared(left = more, right = rest) else byText
    case (one :: more, other :: rest) =>
      val byRank = Integer.compare(rank(one), rank(other))
      if byRank == 0 then compared(left = more, right = rest) else byRank
