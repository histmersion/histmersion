package com.histmersion
package domain.research.verified.critique

sealed abstract class Strength

object Strength:
  case object Strong extends Strength
  case object Weak extends Strength

  private[research] def strong(strength: Strength): Boolean = strength match
    case Strong => true
    case Weak   => false
