package com.histmersion
package domain.research.verified.critique

import stainless.collection.{Cons, List}

final case class Name private[research] (private[research] val id: BigInt)

object Name:
  private[research] def same(one: Name, other: Name): Boolean = one.id == other.id

  private[research] def holds(names: List[Name], name: Name): Boolean = names match
    case Cons(head, tail) => same(one = head, other = name) || holds(tail, name)
    case _                => false
