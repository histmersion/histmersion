package com.histmersion
package domain.research.verified.critique

import stainless.annotation.ghost
import stainless.collection.{Cons, List}
import stainless.lang.StaticChecks.*

final case class Link(src: Work, dst: Work, kind: Kind)

object Link:
  private[research] def disagreement(link: Link): Boolean =
    Kind.disagreeing(link.kind) && !Work.same(one = link.src, other = link.dst)

  private[research] def cited(units: List[List[Work]], work: Work): Boolean = units match
    case Cons(unit, rest) => Work.holds(unit, work) || cited(rest, work)
    case _                => false

  private[research] def same(link: Link, other: Link): Boolean =
    Work.same(one = link.src, other = other.src) && Work.same(one = link.dst, other = other.dst) &&
      Kind.same(kind = link.kind, other = other.kind)

  private[research] def linked(all: List[Link], link: Link): Boolean = all match
    case Cons(head, rest) => same(link = head, other = link) || linked(rest, link)
    case _                => false

  private[research] def within(pending: List[Link], all: List[Link]): Boolean = pending match
    case Cons(link, rest) => linked(all, link) && within(pending = rest, all = all)
    case _                => true

  @ghost private def widened(pending: List[Link], all: List[Link], link: Link): Boolean = {
    require(within(pending = pending, all = all))
    pending match
      case Cons(_, rest) => widened(pending = rest, all = all, link = link)
      case _             => true
  }.ensuring(result => result && within(pending = pending, all = Cons(link, all)))

  @ghost private[research] def reflexive(links: List[Link]): Boolean = {
    links match
      case Cons(link, rest) =>
        assert(Kind.same(kind = link.kind, other = link.kind))
        reflexive(rest) && widened(pending = rest, all = rest, link = link)
      case _ => true
  }.ensuring(result => result && within(pending = links, all = links))
