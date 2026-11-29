package com.histmersion
package web

import org.scalajs.dom

import scala.scalajs.js
import com.histmersion.api.library.GeoHit
import com.histmersion.web.map.GeoBounds
import io.github.iltotore.iron.constraint.any.Pure

final case class Member(
    kind: DotKind,
    n: Member.N,
    mids: List[Member.Mids],
    certainty: Certainty,
    findings: List[GeoHit] = Nil,
    entry: Option[DotEntry] = None,
    cell: Option[GeoBounds] = None,
    undated: Member.Undated = Member.Undated(0)
) derives CanEqual:
  def aggregate: Boolean = cell.isDefined

object Member:

  type N = N.T
  object N extends Newtype[Int, Pure]
  type Mids = Mids.T
  object Mids extends Newtype[Double, Pure]
  type Undated = Undated.T
  object Undated extends Newtype[Int, Pure]
