package com.histmersion
package domain.research.verified.critique

import stainless.annotation.ghost
import stainless.collection.{Cons, List, Nil}
import stainless.lang.decreases
import stainless.lang.StaticChecks.*

final case class Checklist(checks: List[Check], units: List[List[Work]], links: List[Link], reasons: List[Pair]):
  require(
    Checklist.ascending(checks) && Checklist.unique(checks) &&
      Checklist.allValid(checks = checks, all = links, units = units, reasons = reasons) &&
      Checklist.allAttested(checks = checks, all = links, units = units)
  )

object Checklist:
  final case class Asked(units: List[List[Work]], open: List[Work], links: List[Link], reasons: List[Pair])

  def asked: Asked = {
    Asked(units = Nil[List[Work]](), open = Nil[Work](), links = Nil[Link](), reasons = Nil[Pair]())
  }.ensuring(result => result.units.isEmpty && result.open.isEmpty && result.links.isEmpty && result.reasons.isEmpty)

  def citing(asked: Asked, work: Work): Asked = {
    Asked(units = asked.units, open = Cons(work, asked.open), links = asked.links, reasons = asked.reasons)
  }.ensuring(result =>
    result.open.size == asked.open.size + 1 && Work.holds(result.open, work) && result.units.size == asked.units.size
  )

  def closing(asked: Asked): Asked = {
    Asked(units = Cons(asked.open, asked.units), open = Nil[Work](), links = asked.links, reasons = asked.reasons)
  }.ensuring(result => result.units.size == asked.units.size + 1 && result.open.isEmpty)

  def linking(asked: Asked, link: Link): Asked = {
    Asked(units = asked.units, open = asked.open, links = Cons(link, asked.links), reasons = asked.reasons)
  }.ensuring(result => result.links.size == asked.links.size + 1 && Link.linked(result.links, link))

  def giving(asked: Asked, reason: Pair): Asked = {
    Asked(units = asked.units, open = asked.open, links = asked.links, reasons = Cons(reason, asked.reasons))
  }.ensuring(result =>
    result.reasons.size == asked.reasons.size + 1 && reasoned(result.reasons, src = reason.src, dst = reason.dst)
  )

  def decided(asked: Asked): Checklist = {
    of(units = asked.units, links = asked.links, reasons = asked.reasons)
  }.ensuring(result =>
    ascending(result.checks) && unique(result.checks) &&
      allValid(checks = result.checks, all = asked.links, units = asked.units, reasons = asked.reasons) &&
      allAttested(checks = result.checks, all = asked.links, units = asked.units)
  )

  def of(units: List[List[Work]], links: List[Link], reasons: List[Pair]): Checklist = {
    assert(Link.reflexive(links))
    val checks = collected(all = links, units = units, reasons = reasons, pending = links)
    assert(distinct(checks))
    assert(collectedValid(all = links, units = units, reasons = reasons, pending = links))
    Checklist(checks = checks, units = units, links = links, reasons = reasons)
  }.ensuring(result =>
    ascending(result.checks) && unique(result.checks) &&
      allValid(checks = result.checks, all = links, units = units, reasons = reasons) &&
      allAttested(checks = result.checks, all = links, units = units)
  )

  def count(checklist: Checklist): BigInt = {
    checklist.checks.size
  }.ensuring(result => result >= 0 && result == checklist.checks.size)

  def at(checklist: Checklist, index: BigInt, fallback: Check): Check = {
    if 0 <= index && index < checklist.checks.size then
      assert(nthValid(checklist.checks, index, checklist.links, checklist.units, checklist.reasons))
      nth(checklist.checks, index)
    else fallback
  }.ensuring(result =>
    !(0 <= index && index < count(checklist)) || (valid(
      check = result,
      all = checklist.links,
      units = checklist.units,
      reasons = checklist.reasons
    ) && attested(links = checklist.links, units = checklist.units, src = result.src, dst = result.dst))
  )

  @ghost def ordered(checklist: Checklist, first: BigInt, second: BigInt, fallback: Check): Boolean = {
    if 0 <= first && first < second && second < checklist.checks.size then
      nthOrdered(checklist.checks, first = first, second = second)
    else true
  }.ensuring(result =>
    result && (!(0 <= first && first < second && second < count(checklist)) ||
      before(check = at(checklist, first, fallback), other = at(checklist, second, fallback)))
  )

  @ghost def complete(
      units: List[List[Work]],
      links: List[Link],
      reasons: List[Pair],
      src: Work,
      dst: Work
  ): Boolean = {
    Link.reflexive(links) &&
    collectedHolds(all = links, units = units, reasons = reasons, pending = links, src = src, dst = dst)
  }.ensuring(result =>
    result && holds(checks = of(units, links, reasons).checks, src = src, dst = dst) ==
      attested(links = links, units = units, src = src, dst = dst)
  )

  @ghost def kinded(units: List[List[Work]], links: List[Link], src: Work, dst: Work): Boolean = {
    attestedKind(links = links, units = units, src = src, dst = dst)
  }.ensuring(result =>
    result && (!attested(links = links, units = units, src = src, dst = dst) ||
      carries(links = links, units = units, src = src, dst = dst, kind = Kind.Challenges) ||
      carries(links = links, units = units, src = src, dst = dst, kind = Kind.Refutes) ||
      carries(links = links, units = units, src = src, dst = dst, kind = Kind.Updates) ||
      carries(links = links, units = units, src = src, dst = dst, kind = Kind.SupersededBy))
  )

  private[research] def eligible(link: Link, units: List[List[Work]]): Boolean =
    Link.disagreement(link) && (Link.cited(units, link.src) || Link.cited(units, link.dst))

  private[research] def attested(links: List[Link], units: List[List[Work]], src: Work, dst: Work): Boolean =
    links match
      case Cons(link, rest) =>
        (eligible(link, units) && Work.same(one = link.src, other = src) && Work.same(one = link.dst, other = dst)) ||
        attested(links = rest, units = units, src = src, dst = dst)
      case _ => false

  private[research] def carries(links: List[Link], units: List[List[Work]], src: Work, dst: Work, kind: Kind): Boolean =
    links match
      case Cons(link, rest) =>
        (eligible(link, units) && Work.same(one = link.src, other = src) && Work.same(one = link.dst, other = dst) &&
          Kind.same(kind = link.kind, other = kind)) ||
        carries(links = rest, units = units, src = src, dst = dst, kind = kind)
      case _ => false

  private[research] def addressed(units: List[List[Work]], src: Work, dst: Work): Boolean = units match
    case Cons(unit, rest) => (Work.holds(unit, src) && Work.holds(unit, dst)) || addressed(rest, src = src, dst = dst)
    case _                => false

  private[research] def reasoned(reasons: List[Pair], src: Work, dst: Work): Boolean = reasons match
    case Cons(reason, rest) =>
      (Work.same(one = reason.src, other = src) && Work.same(one = reason.dst, other = dst)) ||
      (Work.same(one = reason.src, other = dst) && Work.same(one = reason.dst, other = src)) ||
      reasoned(rest, src = src, dst = dst)
    case _ => false

  private[research] def stateOf(units: List[List[Work]], reasons: List[Pair], src: Work, dst: Work): State =
    if addressed(units, src = src, dst = dst) then State.Addressed
    else if reasoned(reasons, src = src, dst = dst) then State.Reasoned
    else State.Open

  private[research] def valid(check: Check, all: List[Link], units: List[List[Work]], reasons: List[Pair]): Boolean =
    check.challenges == carries(links = all, units = units, src = check.src, dst = check.dst, kind = Kind.Challenges) &&
      check.refutes == carries(links = all, units = units, src = check.src, dst = check.dst, kind = Kind.Refutes) &&
      check.updates == carries(links = all, units = units, src = check.src, dst = check.dst, kind = Kind.Updates) &&
      check.superseded ==
      carries(links = all, units = units, src = check.src, dst = check.dst, kind = Kind.SupersededBy) &&
      State.same(
        state = check.state,
        other = stateOf(units = units, reasons = reasons, src = check.src, dst = check.dst)
      )

  private[research] def allValid(
      checks: List[Check],
      all: List[Link],
      units: List[List[Work]],
      reasons: List[Pair]
  ): Boolean = checks match
    case Cons(check, rest) =>
      valid(check = check, all = all, units = units, reasons = reasons) &&
      allValid(checks = rest, all = all, units = units, reasons = reasons)
    case _ => true

  private[research] def allAttested(checks: List[Check], all: List[Link], units: List[List[Work]]): Boolean =
    checks match
      case Cons(check, rest) =>
        attested(links = all, units = units, src = check.src, dst = check.dst) &&
        allAttested(checks = rest, all = all, units = units)
      case _ => true

  private def checkFor(all: List[Link], units: List[List[Work]], reasons: List[Pair], src: Work, dst: Work): Check = {
    Check(
      src = src,
      dst = dst,
      challenges = carries(links = all, units = units, src = src, dst = dst, kind = Kind.Challenges),
      refutes = carries(links = all, units = units, src = src, dst = dst, kind = Kind.Refutes),
      updates = carries(links = all, units = units, src = src, dst = dst, kind = Kind.Updates),
      superseded = carries(links = all, units = units, src = src, dst = dst, kind = Kind.SupersededBy),
      state = stateOf(units = units, reasons = reasons, src = src, dst = dst)
    )
  }.ensuring(result =>
    valid(check = result, all = all, units = units, reasons = reasons) && Work.same(one = result.src, other = src) &&
      Work.same(one = result.dst, other = dst)
  )

  private[research] def before(check: Check, other: Check): Boolean =
    check.src.id < other.src.id || (check.src.id == other.src.id && check.dst.id < other.dst.id)

  private def keyed(check: Check, src: Work, dst: Work): Boolean =
    Work.same(one = check.src, other = src) && Work.same(one = check.dst, other = dst)

  private[research] def ascending(checks: List[Check]): Boolean = checks match
    case Cons(first, rest @ Cons(second, _)) => before(check = first, other = second) && ascending(rest)
    case _                                   => true

  private[research] def holds(checks: List[Check], src: Work, dst: Work): Boolean = checks match
    case Cons(check, rest) => keyed(check, src = src, dst = dst) || holds(rest, src = src, dst = dst)
    case _                 => false

  private[research] def unique(checks: List[Check]): Boolean = checks match
    case Cons(check, rest) => !holds(rest, src = check.src, dst = check.dst) && unique(rest)
    case _                 => true

  private def nth(checks: List[Check], index: BigInt): Check = {
    require(0 <= index && index < checks.size)
    decreases(index)
    if index == 0 then checks.head else nth(checks.tail, index - 1)
  }

  @ghost private def nthValid(
      checks: List[Check],
      index: BigInt,
      all: List[Link],
      units: List[List[Work]],
      reasons: List[Pair]
  ): Boolean = {
    require(
      0 <= index && index < checks.size && allValid(checks = checks, all = all, units = units, reasons = reasons) &&
        allAttested(checks = checks, all = all, units = units)
    )
    decreases(index)
    if index == 0 then true else nthValid(checks.tail, index - 1, all, units, reasons)
  }.ensuring(result =>
    result && valid(check = nth(checks, index), all = all, units = units, reasons = reasons) &&
      attested(links = all, units = units, src = nth(checks, index).src, dst = nth(checks, index).dst)
  )

  @ghost private def headBefore(checks: List[Check], index: BigInt): Boolean = {
    require(ascending(checks) && 0 < index && index < checks.size)
    decreases(index)
    if index == 1 then true else headBefore(checks.tail, index - 1)
  }.ensuring(result => result && before(check = checks.head, other = nth(checks, index)))

  @ghost private def nthOrdered(checks: List[Check], first: BigInt, second: BigInt): Boolean = {
    require(ascending(checks) && 0 <= first && first < second && second < checks.size)
    decreases(first)
    if first == 0 then headBefore(checks, second)
    else nthOrdered(checks.tail, first = first - 1, second = second - 1)
  }.ensuring(result => result && before(check = nth(checks, first), other = nth(checks, second)))

  private def insert(check: Check, checks: List[Check]): List[Check] = {
    require(ascending(checks))
    checks match
      case Cons(head, tail) =>
        if before(check = check, other = head) then Cons(check, checks)
        else if keyed(head, src = check.src, dst = check.dst) then checks
        else Cons(head, insert(check, tail))
      case _ => Cons(check, Nil[Check]())
  }.ensuring(result =>
    ascending(result) && result.nonEmpty &&
      (keyed(result.head, src = check.src, dst = check.dst) ||
        (checks.nonEmpty && keyed(result.head, src = checks.head.src, dst = checks.head.dst)))
  )

  private def collected(
      all: List[Link],
      units: List[List[Work]],
      reasons: List[Pair],
      pending: List[Link]
  ): List[Check] = {
    require(Link.within(pending = pending, all = all))
    pending match
      case Cons(link, rest) =>
        val later = collected(all = all, units = units, reasons = reasons, pending = rest)
        if eligible(link, units) then
          insert(checkFor(all = all, units = units, reasons = reasons, src = link.src, dst = link.dst), later)
        else later
      case _ => Nil[Check]()
  }.ensuring(result => ascending(result))

  @ghost private def linkedAttested(all: List[Link], link: Link, units: List[List[Work]]): Boolean = {
    require(Link.linked(all, link) && eligible(link, units))
    all match
      case Cons(head, rest) =>
        if Link.same(link = head, other = link) then
          assert(Kind.disagreeing(head.kind) == Kind.disagreeing(link.kind))
          true
        else linkedAttested(rest, link, units)
      case _ => true
  }.ensuring(result => result && attested(links = all, units = units, src = link.src, dst = link.dst))

  @ghost private def inserted(check: Check, checks: List[Check], src: Work, dst: Work): Boolean = {
    require(ascending(checks))
    checks match
      case Cons(head, tail) =>
        if before(check = check, other = head) || keyed(head, src = check.src, dst = check.dst) then true
        else inserted(check, tail, src = src, dst = dst)
      case _ => true
  }.ensuring(result =>
    result && holds(insert(check, checks), src = src, dst = dst) ==
      (keyed(check, src = src, dst = dst) || holds(checks, src = src, dst = dst))
  )

  @ghost private def insertedValid(
      check: Check,
      checks: List[Check],
      all: List[Link],
      units: List[List[Work]],
      reasons: List[Pair]
  ): Boolean = {
    require(
      ascending(checks) && valid(check = check, all = all, units = units, reasons = reasons) &&
        allValid(checks = checks, all = all, units = units, reasons = reasons) &&
        attested(links = all, units = units, src = check.src, dst = check.dst) &&
        allAttested(checks = checks, all = all, units = units)
    )
    checks match
      case Cons(head, tail) =>
        if before(check = check, other = head) || keyed(head, src = check.src, dst = check.dst) then true
        else insertedValid(check, tail, all = all, units = units, reasons = reasons)
      case _ => true
  }.ensuring(result =>
    result && allValid(checks = insert(check, checks), all = all, units = units, reasons = reasons) &&
      allAttested(checks = insert(check, checks), all = all, units = units)
  )

  @ghost private def collectedHolds(
      all: List[Link],
      units: List[List[Work]],
      reasons: List[Pair],
      pending: List[Link],
      src: Work,
      dst: Work
  ): Boolean = {
    require(Link.within(pending = pending, all = all))
    pending match
      case Cons(link, rest) =>
        val later = collected(all = all, units = units, reasons = reasons, pending = rest)
        collectedHolds(all = all, units = units, reasons = reasons, pending = rest, src = src, dst = dst) &&
        (!eligible(link, units) ||
          inserted(
            checkFor(all = all, units = units, reasons = reasons, src = link.src, dst = link.dst),
            later,
            src = src,
            dst = dst
          ))
      case _ => true
  }.ensuring(result =>
    result && holds(collected(all = all, units = units, reasons = reasons, pending = pending), src = src, dst = dst) ==
      attested(links = pending, units = units, src = src, dst = dst)
  )

  @ghost private def collectedValid(
      all: List[Link],
      units: List[List[Work]],
      reasons: List[Pair],
      pending: List[Link]
  ): Boolean = {
    require(Link.within(pending = pending, all = all))
    pending match
      case Cons(link, rest) =>
        val later = collected(all = all, units = units, reasons = reasons, pending = rest)
        collectedValid(all = all, units = units, reasons = reasons, pending = rest) &&
        (!eligible(link, units) || (linkedAttested(all, link, units) &&
          insertedValid(
            checkFor(all = all, units = units, reasons = reasons, src = link.src, dst = link.dst),
            later,
            all = all,
            units = units,
            reasons = reasons
          )))
      case _ => true
  }.ensuring(result =>
    result && allValid(
      checks = collected(all = all, units = units, reasons = reasons, pending = pending),
      all = all,
      units = units,
      reasons = reasons
    ) && allAttested(
      checks = collected(all = all, units = units, reasons = reasons, pending = pending),
      all = all,
      units = units
    )
  )

  @ghost private def absent(check: Check, checks: List[Check]): Boolean = {
    require(ascending(checks) && (checks.isEmpty || before(check = check, other = checks.head)))
    checks match
      case Cons(_, tail) => absent(check, tail)
      case _             => true
  }.ensuring(result => result && !holds(checks, src = check.src, dst = check.dst))

  @ghost private def distinct(checks: List[Check]): Boolean = {
    require(ascending(checks))
    checks match
      case Cons(head, tail) => absent(head, tail) && distinct(tail)
      case _                => true
  }.ensuring(result => result && unique(checks))

  @ghost private def attestedKind(links: List[Link], units: List[List[Work]], src: Work, dst: Work): Boolean = {
    links match
      case Cons(_, rest) => attestedKind(links = rest, units = units, src = src, dst = dst)
      case _             => true
  }.ensuring(result =>
    result && (!attested(links = links, units = units, src = src, dst = dst) ||
      carries(links = links, units = units, src = src, dst = dst, kind = Kind.Challenges) ||
      carries(links = links, units = units, src = src, dst = dst, kind = Kind.Refutes) ||
      carries(links = links, units = units, src = src, dst = dst, kind = Kind.Updates) ||
      carries(links = links, units = units, src = src, dst = dst, kind = Kind.SupersededBy))
  )
