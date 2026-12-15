package com.histmersion
package domain.research.verified.critique

import stainless.annotation.ghost
import stainless.collection.{Cons, List, Nil}
import stainless.lang.{decreases, None, Option, Some}
import stainless.lang.StaticChecks.*

final case class Repairs(
    hits: List[Hit],
    unit: List[Work],
    anywhere: List[Work],
    names: List[Name],
    links: List[Link],
    evidence: List[Evidence]
):
  require(
    Repairs.ascending(hits) && Repairs.unique(hits) &&
      Repairs.allValid(hits = hits, all = links, unit = unit, anywhere = anywhere, names = names, evidence = evidence)
  )

object Repairs:
  final case class Asked(
      unit: List[Work],
      anywhere: List[Work],
      names: List[Name],
      links: List[Link],
      evidence: List[Evidence]
  )

  def asked: Asked = {
    Asked(
      unit = Nil[Work](),
      anywhere = Nil[Work](),
      names = Nil[Name](),
      links = Nil[Link](),
      evidence = Nil[Evidence]()
    )
  }.ensuring(result =>
    result.unit.isEmpty && result.anywhere.isEmpty && result.names.isEmpty && result.links.isEmpty &&
      result.evidence.isEmpty
  )

  def citing(asked: Asked, work: Work): Asked = {
    Asked(
      unit = Cons(work, asked.unit),
      anywhere = asked.anywhere,
      names = asked.names,
      links = asked.links,
      evidence = asked.evidence
    )
  }.ensuring(result => result.unit.size == asked.unit.size + 1 && Work.holds(result.unit, work))

  def spreading(asked: Asked, work: Work): Asked = {
    Asked(
      unit = asked.unit,
      anywhere = Cons(work, asked.anywhere),
      names = asked.names,
      links = asked.links,
      evidence = asked.evidence
    )
  }.ensuring(result => result.anywhere.size == asked.anywhere.size + 1 && Work.holds(result.anywhere, work))

  def naming(asked: Asked, name: Name): Asked = {
    Asked(
      unit = asked.unit,
      anywhere = asked.anywhere,
      names = Cons(name, asked.names),
      links = asked.links,
      evidence = asked.evidence
    )
  }.ensuring(result => result.names.size == asked.names.size + 1 && Name.holds(result.names, name))

  def linking(asked: Asked, link: Link): Asked = {
    Asked(
      unit = asked.unit,
      anywhere = asked.anywhere,
      names = asked.names,
      links = Cons(link, asked.links),
      evidence = asked.evidence
    )
  }.ensuring(result => result.links.size == asked.links.size + 1 && Link.linked(result.links, link))

  def evidencing(asked: Asked, found: Evidence): Asked = {
    Asked(
      unit = asked.unit,
      anywhere = asked.anywhere,
      names = asked.names,
      links = asked.links,
      evidence = Cons(found, asked.evidence)
    )
  }.ensuring(result =>
    result.evidence.size == asked.evidence.size + 1 && evidenceOf(result.evidence, found.partner).isDefined
  )

  def decided(asked: Asked): Repairs = {
    of(
      unit = asked.unit,
      anywhere = asked.anywhere,
      names = asked.names,
      links = asked.links,
      evidence = asked.evidence
    )
  }.ensuring(result =>
    ascending(result.hits) && unique(result.hits) && allValid(
      hits = result.hits,
      all = asked.links,
      unit = asked.unit,
      anywhere = asked.anywhere,
      names = asked.names,
      evidence = asked.evidence
    )
  )

  def count(repairs: Repairs): BigInt = {
    repairs.hits.size
  }.ensuring(result => result >= 0 && result == repairs.hits.size)

  def at(repairs: Repairs, index: BigInt, fallback: Hit): Hit = {
    if 0 <= index && index < repairs.hits.size then
      assert(
        nthValid(
          repairs.hits,
          index,
          all = repairs.links,
          unit = repairs.unit,
          anywhere = repairs.anywhere,
          names = repairs.names,
          evidence = repairs.evidence
        )
      )
      nth(repairs.hits, index)
    else fallback
  }.ensuring(result =>
    !(0 <= index && index < count(repairs)) || valid(
      result,
      all = repairs.links,
      unit = repairs.unit,
      anywhere = repairs.anywhere,
      names = repairs.names,
      evidence = repairs.evidence
    )
  )

  @ghost def ordered(repairs: Repairs, first: BigInt, second: BigInt, fallback: Hit): Boolean = {
    if 0 <= first && first < second && second < repairs.hits.size then
      nthOrdered(repairs.hits, first = first, second = second)
    else true
  }.ensuring(result =>
    result && (!(0 <= first && first < second && second < count(repairs)) ||
      at(repairs, first, fallback).partner.id < at(repairs, second, fallback).partner.id)
  )

  def of(
      unit: List[Work],
      anywhere: List[Work],
      names: List[Name],
      links: List[Link],
      evidence: List[Evidence]
  ): Repairs = {
    assert(Link.reflexive(links))
    val hits = collected(
      all = links,
      unit = unit,
      anywhere = anywhere,
      names = names,
      evidence = evidence,
      pending = links
    )
    assert(distinct(hits))
    assert(
      collectedValid(all = links, unit = unit, anywhere = anywhere, names = names, evidence = evidence, pending = links)
    )
    Repairs(hits = hits, unit = unit, anywhere = anywhere, names = names, links = links, evidence = evidence)
  }.ensuring(result =>
    ascending(result.hits) && unique(result.hits) &&
      allValid(hits = result.hits, all = links, unit = unit, anywhere = anywhere, names = names, evidence = evidence)
  )

  @ghost def complete(
      unit: List[Work],
      anywhere: List[Work],
      names: List[Name],
      links: List[Link],
      evidence: List[Evidence],
      partner: Work
  ): Boolean = {
    Link.reflexive(links) &&
    collectedHolds(
      all = links,
      unit = unit,
      anywhere = anywhere,
      names = names,
      evidence = evidence,
      pending = links,
      partner = partner
    ) && offeredEligible(links = links, unit = unit, evidence = evidence, partner = partner)
  }.ensuring(result =>
    result && holds(hits = of(unit = unit, anywhere = anywhere, names, links, evidence).hits, partner = partner) ==
      eligible(all = links, unit = unit, evidence = evidence, partner = partner)
  )

  @ghost def lowest(unit: List[Work], links: List[Link], partner: Work, critic: Work): Boolean = {
    if Work.holds(unit, critic) && !Work.holds(unit, partner) && joinedBy(links, partner = partner, critic = critic)
    then below(links, unit, partner = partner, critic = critic)
    else true
  }.ensuring(result =>
    result && (!(Work.holds(unit, critic) && !Work.holds(unit, partner) &&
      joinedBy(links, partner = partner, critic = critic)) || (criticOf(links, unit, partner).isDefined &&
      criticOf(links, unit, partner).get.id <= critic.id))
  )

  private[research] def joins(link: Link, partner: Work, critic: Work): Boolean =
    Link.disagreement(link) && ((Work
      .same(one = link.src, other = critic) && Work.same(one = link.dst, other = partner)) ||
      (Work.same(one = link.src, other = partner) && Work.same(one = link.dst, other = critic)))

  private[research] def joinedBy(links: List[Link], partner: Work, critic: Work): Boolean = links match
    case Cons(link, rest) =>
      joins(link, partner = partner, critic = critic) || joinedBy(rest, partner = partner, critic = critic)
    case _ => false

  private def endFor(link: Link, unit: List[Work], partner: Work): Option[Work] = {
    if Link.disagreement(link) && Work.same(one = link.dst, other = partner) && Work.holds(unit, link.src) then
      Some(link.src)
    else if Link.disagreement(link) && Work.same(one = link.src, other = partner) && Work.holds(unit, link.dst) then
      Some(link.dst)
    else None[Work]()
  }.ensuring(result =>
    result.isEmpty || (Work.holds(unit, result.get) && joins(link, partner = partner, critic = result.get))
  )

  private[research] def reachable(links: List[Link], unit: List[Work], partner: Work): Boolean = links match
    case Cons(link, rest) => endFor(link, unit, partner).isDefined || reachable(rest, unit, partner)
    case _                => false

  private[research] def criticOf(links: List[Link], unit: List[Work], partner: Work): Option[Work] = {
    links match
      case Cons(link, rest) =>
        val here = endFor(link, unit, partner)
        val there = criticOf(rest, unit, partner)
        if here.isEmpty then there
        else if there.isEmpty || here.get.id <= there.get.id then here
        else there
      case _ => None[Work]()
  }.ensuring(result =>
    result.isDefined == reachable(links, unit, partner) &&
      (result.isEmpty || (Work.holds(unit, result.get) && joinedBy(links, partner = partner, critic = result.get)))
  )

  private[research] def evidenceOf(evidence: List[Evidence], partner: Work): Option[Evidence] = {
    evidence match
      case Cons(found, rest) =>
        if Work.same(one = found.partner, other = partner) then Some(found) else evidenceOf(rest, partner)
      case _ => None[Evidence]()
  }.ensuring(result => result.isEmpty || Work.same(one = result.get.partner, other = partner))

  private[research] def eligible(all: List[Link], unit: List[Work], evidence: List[Evidence], partner: Work): Boolean =
    !Work.holds(unit, partner) && reachable(all, unit, partner) && evidenceOf(evidence, partner).isDefined

  private def partnerOf(link: Link, unit: List[Work]): Option[Work] = {
    if Link.disagreement(link) && Work.holds(unit, link.src) && !Work.holds(unit, link.dst) then Some(link.dst)
    else if Link.disagreement(link) && Work.holds(unit, link.dst) && !Work.holds(unit, link.src) then Some(link.src)
    else None[Work]()
  }.ensuring(result => result.isEmpty || (!Work.holds(unit, result.get) && endFor(link, unit, result.get).isDefined))

  private[research] def rival(
      links: List[Link],
      unit: List[Work],
      evidence: List[Evidence],
      partner: Work,
      name: Name
  ): Boolean = links match
    case Cons(link, rest) =>
      val other = partnerOf(link, unit)
      (other.isDefined && !Work.same(one = other.get, other = partner) && evidenceOf(evidence, other.get).isDefined &&
        Name.same(one = evidenceOf(evidence, other.get).get.name, other = name)) ||
      rival(rest, unit, evidence, partner = partner, name = name)
    case _ => false

  private[research] def shared(
      all: List[Link],
      unit: List[Work],
      evidence: List[Evidence],
      names: List[Name],
      partner: Work,
      name: Name
  ): Boolean = Name.holds(names, name) || rival(all, unit, evidence, partner = partner, name = name)

  private[research] def valid(
      hit: Hit,
      all: List[Link],
      unit: List[Work],
      anywhere: List[Work],
      names: List[Name],
      evidence: List[Evidence]
  ): Boolean =
    eligible(all = all, unit = unit, evidence = evidence, partner = hit.partner) &&
      Work.same(one = hit.critic, other = criticOf(all, unit, hit.partner).get) && Work.holds(unit, hit.critic) &&
      joinedBy(all, partner = hit.partner, critic = hit.critic) &&
      Name.same(one = hit.name, other = evidenceOf(evidence, hit.partner).get.name) &&
      hit.mechanical == (Work.holds(anywhere, hit.partner) &&
        (Strength.strong(evidenceOf(evidence, hit.partner).get.strength) ||
          !shared(all = all, unit = unit, evidence = evidence, names = names, partner = hit.partner, name = hit.name)))

  private[research] def allValid(
      hits: List[Hit],
      all: List[Link],
      unit: List[Work],
      anywhere: List[Work],
      names: List[Name],
      evidence: List[Evidence]
  ): Boolean = hits match
    case Cons(hit, rest) =>
      valid(hit, all = all, unit = unit, anywhere = anywhere, names = names, evidence = evidence) &&
      allValid(rest, all = all, unit = unit, anywhere = anywhere, names = names, evidence = evidence)
    case _ => true

  private def hitFor(
      all: List[Link],
      unit: List[Work],
      anywhere: List[Work],
      names: List[Name],
      evidence: List[Evidence],
      partner: Work
  ): Hit = {
    require(eligible(all = all, unit = unit, evidence = evidence, partner = partner))
    val found = evidenceOf(evidence, partner).get
    Hit(
      partner = partner,
      critic = criticOf(all, unit, partner).get,
      name = found.name,
      mechanical = Work.holds(anywhere, partner) && (Strength.strong(found.strength) ||
        !shared(all = all, unit = unit, evidence = evidence, names = names, partner = partner, name = found.name))
    )
  }.ensuring(result =>
    valid(result, all = all, unit = unit, anywhere = anywhere, names = names, evidence = evidence) &&
      Work.same(one = result.partner, other = partner)
  )

  private[research] def ascending(hits: List[Hit]): Boolean = hits match
    case Cons(first, rest @ Cons(second, _)) => first.partner.id < second.partner.id && ascending(rest)
    case _                                   => true

  private[research] def holds(hits: List[Hit], partner: Work): Boolean = hits match
    case Cons(hit, rest) => Work.same(one = hit.partner, other = partner) || holds(rest, partner)
    case _               => false

  private[research] def unique(hits: List[Hit]): Boolean = hits match
    case Cons(hit, rest) => !holds(rest, hit.partner) && unique(rest)
    case _               => true

  private def insert(hit: Hit, hits: List[Hit]): List[Hit] = {
    require(ascending(hits))
    hits match
      case Cons(head, tail) =>
        if hit.partner.id < head.partner.id then Cons(hit, hits)
        else if hit.partner.id == head.partner.id then hits
        else Cons(head, insert(hit, tail))
      case _ => Cons(hit, Nil[Hit]())
  }.ensuring(result =>
    ascending(result) && result.nonEmpty &&
      (result.head.partner.id == hit.partner.id || (hits.nonEmpty && result.head.partner.id == hits.head.partner.id))
  )

  private def collected(
      all: List[Link],
      unit: List[Work],
      anywhere: List[Work],
      names: List[Name],
      evidence: List[Evidence],
      pending: List[Link]
  ): List[Hit] = {
    require(Link.within(pending = pending, all = all))
    pending match
      case Cons(link, rest) =>
        val later =
          collected(all = all, unit = unit, anywhere = anywhere, names = names, evidence = evidence, pending = rest)
        val partner = partnerOf(link, unit)
        if partner.isDefined && evidenceOf(evidence, partner.get).isDefined then
          assert(reached(all, link, unit, partner.get))
          insert(
            hitFor(
              all = all,
              unit = unit,
              anywhere = anywhere,
              names = names,
              evidence = evidence,
              partner = partner.get
            ),
            later
          )
        else later
      case _ => Nil[Hit]()
  }.ensuring(result => ascending(result))

  private[research] def offered(
      pending: List[Link],
      unit: List[Work],
      evidence: List[Evidence],
      partner: Work
  ): Boolean =
    pending match
      case Cons(link, rest) =>
        val other = partnerOf(link, unit)
        (other.isDefined && Work.same(one = other.get, other = partner) && evidenceOf(evidence, partner).isDefined) ||
        offered(rest, unit, evidence, partner)
      case _ => false

  private def nth(hits: List[Hit], index: BigInt): Hit = {
    require(0 <= index && index < hits.size)
    decreases(index)
    if index == 0 then hits.head else nth(hits.tail, index - 1)
  }

  @ghost private def nthValid(
      hits: List[Hit],
      index: BigInt,
      all: List[Link],
      unit: List[Work],
      anywhere: List[Work],
      names: List[Name],
      evidence: List[Evidence]
  ): Boolean = {
    require(
      0 <= index && index < hits.size &&
        allValid(hits, all = all, unit = unit, anywhere = anywhere, names = names, evidence = evidence)
    )
    decreases(index)
    if index == 0 then true
    else nthValid(hits.tail, index - 1, all = all, unit = unit, anywhere = anywhere, names = names, evidence = evidence)
  }.ensuring(result =>
    result && valid(nth(hits, index), all = all, unit = unit, anywhere = anywhere, names = names, evidence = evidence)
  )

  @ghost private def headBefore(hits: List[Hit], index: BigInt): Boolean = {
    require(ascending(hits) && 0 < index && index < hits.size)
    decreases(index)
    if index == 1 then true else headBefore(hits.tail, index - 1)
  }.ensuring(result => result && hits.head.partner.id < nth(hits, index).partner.id)

  @ghost private def nthOrdered(hits: List[Hit], first: BigInt, second: BigInt): Boolean = {
    require(ascending(hits) && 0 <= first && first < second && second < hits.size)
    decreases(first)
    if first == 0 then headBefore(hits, second)
    else nthOrdered(hits.tail, first = first - 1, second = second - 1)
  }.ensuring(result => result && nth(hits, first).partner.id < nth(hits, second).partner.id)

  @ghost private def reached(all: List[Link], link: Link, unit: List[Work], partner: Work): Boolean = {
    require(Link.linked(all, link) && endFor(link, unit, partner).isDefined)
    all match
      case Cons(head, rest) =>
        if Link.same(link = head, other = link) then
          assert(Kind.disagreeing(head.kind) == Kind.disagreeing(link.kind))
          true
        else reached(rest, link, unit, partner)
      case _ => true
  }.ensuring(result => result && reachable(all, unit, partner))

  @ghost private def below(links: List[Link], unit: List[Work], partner: Work, critic: Work): Boolean = {
    require(
      Work.holds(unit, critic) && !Work.holds(unit, partner) && joinedBy(links, partner = partner, critic = critic)
    )
    links match
      case Cons(link, rest) =>
        if joins(link, partner = partner, critic = critic) then true
        else below(rest, unit, partner = partner, critic = critic)
      case _ => true
  }.ensuring(result =>
    result && criticOf(links, unit, partner).isDefined && criticOf(links, unit, partner).get.id <= critic.id
  )

  @ghost private def offeredEligible(
      links: List[Link],
      unit: List[Work],
      evidence: List[Evidence],
      partner: Work
  ): Boolean = {
    links match
      case Cons(_, rest) => offeredEligible(rest, unit, evidence, partner)
      case _             => true
  }.ensuring(result =>
    result && offered(links, unit, evidence, partner) == eligible(
      all = links,
      unit = unit,
      evidence = evidence,
      partner = partner
    )
  )

  @ghost private def inserted(hit: Hit, hits: List[Hit], partner: Work): Boolean = {
    require(ascending(hits))
    hits match
      case Cons(head, tail) =>
        if hit.partner.id <= head.partner.id then true else inserted(hit, tail, partner)
      case _ => true
  }.ensuring(result =>
    result && holds(insert(hit, hits), partner) == (Work
      .same(one = hit.partner, other = partner) || holds(hits, partner))
  )

  @ghost private def insertedValid(
      hit: Hit,
      hits: List[Hit],
      all: List[Link],
      unit: List[Work],
      anywhere: List[Work],
      names: List[Name],
      evidence: List[Evidence]
  ): Boolean = {
    require(
      ascending(hits) && valid(hit, all = all, unit = unit, anywhere = anywhere, names = names, evidence = evidence) &&
        allValid(hits, all = all, unit = unit, anywhere = anywhere, names = names, evidence = evidence)
    )
    hits match
      case Cons(head, tail) =>
        if hit.partner.id <= head.partner.id then true
        else insertedValid(hit, tail, all = all, unit = unit, anywhere = anywhere, names = names, evidence = evidence)
      case _ => true
  }.ensuring(result =>
    result && allValid(
      insert(hit, hits),
      all = all,
      unit = unit,
      anywhere = anywhere,
      names = names,
      evidence = evidence
    )
  )

  @ghost private def collectedHolds(
      all: List[Link],
      unit: List[Work],
      anywhere: List[Work],
      names: List[Name],
      evidence: List[Evidence],
      pending: List[Link],
      partner: Work
  ): Boolean = {
    require(Link.within(pending = pending, all = all))
    pending match
      case Cons(link, rest) =>
        val later =
          collected(all = all, unit = unit, anywhere = anywhere, names = names, evidence = evidence, pending = rest)
        val other = partnerOf(link, unit)
        collectedHolds(
          all = all,
          unit = unit,
          anywhere = anywhere,
          names = names,
          evidence = evidence,
          pending = rest,
          partner = partner
        ) && (!(other.isDefined && evidenceOf(evidence, other.get).isDefined) || (reached(
          all,
          link,
          unit,
          other.get
        ) && inserted(
          hitFor(all = all, unit = unit, anywhere = anywhere, names = names, evidence = evidence, partner = other.get),
          later,
          partner
        )))
      case _ => true
  }.ensuring(result =>
    result && holds(
      collected(all = all, unit = unit, anywhere = anywhere, names = names, evidence = evidence, pending = pending),
      partner
    ) == offered(pending, unit, evidence, partner)
  )

  @ghost private def collectedValid(
      all: List[Link],
      unit: List[Work],
      anywhere: List[Work],
      names: List[Name],
      evidence: List[Evidence],
      pending: List[Link]
  ): Boolean = {
    require(Link.within(pending = pending, all = all))
    pending match
      case Cons(link, rest) =>
        val later =
          collected(all = all, unit = unit, anywhere = anywhere, names = names, evidence = evidence, pending = rest)
        val other = partnerOf(link, unit)
        collectedValid(
          all = all,
          unit = unit,
          anywhere = anywhere,
          names = names,
          evidence = evidence,
          pending = rest
        ) &&
        (!(other.isDefined && evidenceOf(evidence, other.get).isDefined) || (reached(
          all,
          link,
          unit,
          other.get
        ) && insertedValid(
          hitFor(all = all, unit = unit, anywhere = anywhere, names = names, evidence = evidence, partner = other.get),
          later,
          all = all,
          unit = unit,
          anywhere = anywhere,
          names = names,
          evidence = evidence
        )))
      case _ => true
  }.ensuring(result =>
    result && allValid(
      collected(all = all, unit = unit, anywhere = anywhere, names = names, evidence = evidence, pending = pending),
      all = all,
      unit = unit,
      anywhere = anywhere,
      names = names,
      evidence = evidence
    )
  )

  @ghost private def absent(hit: Hit, hits: List[Hit]): Boolean = {
    require(ascending(hits) && (hits.isEmpty || hit.partner.id < hits.head.partner.id))
    hits match
      case Cons(_, tail) => absent(hit, tail)
      case _             => true
  }.ensuring(result => result && !holds(hits, hit.partner))

  @ghost private def distinct(hits: List[Hit]): Boolean = {
    require(ascending(hits))
    hits match
      case Cons(head, tail) => absent(head, tail) && distinct(tail)
      case _                => true
  }.ensuring(result => result && unique(hits))
