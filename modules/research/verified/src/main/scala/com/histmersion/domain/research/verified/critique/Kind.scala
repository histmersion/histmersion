package com.histmersion
package domain.research.verified.critique

sealed abstract class Kind

object Kind:
  case object Challenges extends Kind
  case object Refutes extends Kind
  case object Updates extends Kind
  case object SupersededBy extends Kind
  case object Unrelated extends Kind

  private[research] def disagreeing(kind: Kind): Boolean = kind match
    case Challenges | Refutes | Updates | SupersededBy => true
    case Unrelated                                     => false

  private[research] def same(kind: Kind, other: Kind): Boolean = (kind, other) match
    case (Challenges, Challenges) | (Refutes, Refutes) | (Updates, Updates) => true
    case (SupersededBy, SupersededBy) | (Unrelated, Unrelated)               => true
    case _                                                                  => false
