package com.histmersion
package domain.research.verified.critique

sealed abstract class State

object State:
  case object Addressed extends State
  case object Reasoned extends State
  case object Open extends State

  private[research] def same(state: State, other: State): Boolean = (state, other) match
    case (Addressed, Addressed) | (Reasoned, Reasoned) | (Open, Open) => true
    case _                                                            => false
