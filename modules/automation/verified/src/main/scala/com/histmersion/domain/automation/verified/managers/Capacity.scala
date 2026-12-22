package com.histmersion
package domain.automation.verified.managers

import stainless.collection.{Cons, List, Nil}
import stainless.lang.decreases
import stainless.lang.StaticChecks.*

final case class Capacity(level: BigInt, shares: List[BigInt])

object Capacity:
  private def atLeast(floor: BigInt, value: BigInt): BigInt = if value >= floor then value else floor

  private def atMost(ceiling: BigInt, value: BigInt): BigInt = if value <= ceiling then value else ceiling

  private def wanted(demand: BigInt): BigInt = atLeast(floor = BigInt(0), value = demand)

  def none: List[BigInt] = {
    Nil[BigInt]()
  }.ensuring(result => result.size == 0)

  def preceded(demands: List[BigInt], demand: BigInt): List[BigInt] = {
    Cons(demand, demands)
  }.ensuring(result => result.size == demands.size + 1)

  def shareAt(capacity: Capacity, index: BigInt): BigInt = {
    if index >= 0 && index < capacity.shares.size then capacity.shares(index) else BigInt(0)
  }.ensuring(result => index >= 0 && index < capacity.shares.size || result == 0)

  def demand(available: BigInt, quota: BigInt): BigInt = {
    wanted(atMost(ceiling = quota, value = available))
  }.ensuring(result => result >= 0 && (available < 0 || result <= available) && (quota < 0 || result <= quota))

  private[managers] def total(shares: List[BigInt]): BigInt = shares match
    case Cons(share, rest) => share + total(rest)
    case _                 => BigInt(0)

  private[managers] def top(demands: List[BigInt]): BigInt = {
    demands match
      case Cons(first, rest) => atLeast(floor = wanted(first), value = top(rest))
      case _                 => BigInt(0)
  }.ensuring(result => result >= 0)

  private[managers] def floor(demands: List[BigInt], level: BigInt): BigInt = {
    require(level >= 0)
    demands match
      case Cons(first, rest) => atMost(ceiling = level, value = wanted(first)) + floor(demands = rest, level = level)
      case _                 => BigInt(0)
  }.ensuring(result => result >= 0 && (level != 0 || result == 0))

  private[managers] def within(shares: List[BigInt], demands: List[BigInt], level: BigInt): Boolean =
    (shares, demands) match
      case (Cons(share, rest), Cons(first, others)) =>
        share >= atMost(ceiling = level, value = wanted(first)) && share <= wanted(first) && share <= level + 1 &&
        within(shares = rest, demands = others, level = level)
      case _ => shares.isEmpty && demands.isEmpty

  private[managers] def levelled(demands: List[BigInt], room: BigInt, level: BigInt): BigInt = {
    require(level >= 0 && floor(demands = demands, level = level) <= room)
    decreases(atLeast(floor = BigInt(0), value = top(demands) - level))
    if level < top(demands) && floor(demands = demands, level = level + 1) <= room then
      levelled(demands = demands, room = room, level = level + 1)
    else level
  }.ensuring(result => result >= 0 && floor(demands = demands, level = result) <= room)

  private[managers] def topped(demands: List[BigInt], level: BigInt, spare: BigInt): List[BigInt] = {
    require(level >= 0 && spare >= 0)
    demands match
      case Cons(first, rest) =>
        val base = atMost(ceiling = level, value = wanted(first))
        if spare > 0 && wanted(first) > level then
          Cons(base + 1, topped(demands = rest, level = level, spare = spare - 1))
        else Cons(base, topped(demands = rest, level = level, spare = spare))
      case _ => Nil[BigInt]()
  }.ensuring(result =>
    result.size == demands.size && total(result) <= floor(demands = demands, level = level) + spare &&
      within(shares = result, demands = demands, level = level)
  )

  def shared(demands: List[BigInt], room: BigInt): Capacity = {
    val free = atLeast(floor = BigInt(0), value = room)
    val level = levelled(demands = demands, room = free, level = BigInt(0))
    Capacity(level, topped(demands = demands, level = level, spare = free - floor(demands = demands, level = level)))
  }.ensuring(result =>
    result.level >= 0 && result.shares.size == demands.size &&
      total(result.shares) <= atLeast(floor = BigInt(0), value = room) &&
      within(shares = result.shares, demands = demands, level = result.level)
  )
