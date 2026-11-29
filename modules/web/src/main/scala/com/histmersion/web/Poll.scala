package com.histmersion
package web

import com.raquo.laminar.api.L.*
import org.scalajs.dom
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

object Poll:
  enum DataChanged derives CanEqual:
    case Changed, Unchanged
  object DataChanged:
    extension (dataChanged: DataChanged) def changed: Boolean = dataChanged == Changed
  enum LiveMode derives CanEqual:
    case Live, Paused
  object LiveMode:
    extension (liveMode: LiveMode) def live: Boolean = liveMode == Live
  type Revision = Revision.T
  object Revision extends Newtype[Int, Pure]

  val FirstMs = 1000
  val MaxMs = 15000
  val Factor = 1.6

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def next(previous: Option[Revision], live: LiveMode, changed: DataChanged): Option[Revision] =
    if !live.live then None
    else if changed.changed then Some(Revision(FirstMs))
    else Some(Revision(previous.fold(FirstMs)(p => math.min(MaxMs, math.round(p.value * Factor).toInt))))
