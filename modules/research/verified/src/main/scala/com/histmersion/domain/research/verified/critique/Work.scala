package com.histmersion
package domain.research.verified.critique

import stainless.collection.{Cons, List}

final case class Work private[research] (private[research] val id: BigInt)

object Work:
  private[research] def same(one: Work, other: Work): Boolean = one.id == other.id

  private[research] def holds(works: List[Work], work: Work): Boolean = works match
    case Cons(head, tail) => same(one = head, other = work) || holds(tail, work)
    case _                => false
