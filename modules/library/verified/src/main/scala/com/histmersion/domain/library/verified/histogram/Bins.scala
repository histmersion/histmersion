package com.histmersion
package domain.library.verified.histogram

import stainless.lang.{None, Option, Some}
import stainless.lang.StaticChecks.*

final case class Bins private (lowest: BigInt, highest: BigInt, width: BigInt):
  require(lowest <= highest && lowest != 0 && highest != 0 && width >= 1)

object Bins:
  def of(from: BigInt, to: BigInt, width: BigInt): Option[Bins] = {
    if width < 1 || from == 0 || to == 0 then None[Bins]()
    else if from <= to then Some(new Bins(lowest = from, highest = to, width = width))
    else Some(new Bins(lowest = to, highest = from, width = width))
  }.ensuring(result =>
    result.isDefined == (width >= 1 && from != 0 && to != 0) && (result.isEmpty || (
      result.get.width == width &&
        (result.get.lowest == from || result.get.lowest == to) &&
        (result.get.highest == from || result.get.highest == to)
    ))
  )

  def spanning(from: BigInt, to: BigInt, width: BigInt): Bins = {
    val positive = if width < 1 then BigInt(1) else width
    val one = if from == 0 then BigInt(1) else from
    val other = if to == 0 then BigInt(1) else to
    if one <= other then new Bins(lowest = one, highest = other, width = positive)
    else new Bins(lowest = other, highest = one, width = positive)
  }.ensuring(result =>
    result.width == (if width < 1 then BigInt(1) else width) &&
      (result.lowest == (if from == 0 then BigInt(1) else from) ||
        result.lowest == (if to == 0 then BigInt(1) else to)) &&
      (result.highest == (if from == 0 then BigInt(1) else from) ||
        result.highest == (if to == 0 then BigInt(1) else to))
  )

  def widthFor(span: BigInt): BigInt = {
    val distance = if span < 0 then -span else span
    if distance >= 20_000 then BigInt(5_000)
    else if distance >= 5_000 then BigInt(1_000)
    else if distance >= 1_000 then BigInt(100)
    else BigInt(10)
  }.ensuring(result => result == 10 || result == 100 || result == 1_000 || result == 5_000)

  def finer(width: BigInt): BigInt = {
    if width > 1_000 then BigInt(1_000)
    else if width > 100 then BigInt(100)
    else BigInt(10)
  }.ensuring(result => result >= 10 && (width <= 10 || result < width))

  def first(bins: Bins): BigInt = {
    bins.lowest - bins.lowest.mod(bins.width)
  }.ensuring(result => result <= bins.lowest && bins.lowest < result + bins.width && result.mod(bins.width) == 0)

  def count(bins: Bins): BigInt = {
    val missing = if bins.width == 1 && bins.lowest < 0 && bins.highest > 0 then BigInt(1) else BigInt(0)
    (bins.highest - first(bins)) / bins.width + 1 - missing
  }.ensuring(result => result >= 1 && start(bins, result - 1) <= bins.highest && bins.highest <= end(bins, result - 1))

  def start(bins: Bins, index: BigInt): BigInt = {
    val raw = coordinate(bins, index)
    if raw == 0 then BigInt(1) else raw
  }.ensuring(result => result != 0 && (result == coordinate(bins, index) || coordinate(bins, index) == 0))

  def end(bins: Bins, index: BigInt): BigInt = {
    val raw = coordinate(bins, index) + bins.width - 1
    if raw == 0 then BigInt(-1) else raw
  }.ensuring(result =>
    result != 0 && start(bins, index) <= result &&
      (if result == -1 then BigInt(1) else result + 1) == start(bins, index + 1)
  )

  private def coordinate(bins: Bins, index: BigInt): BigInt = {
    val raw = first(bins) + index * bins.width
    if bins.width != 1 then raw
    else if bins.lowest < 0 && raw >= 0 then raw + 1
    else if bins.lowest > 0 && raw <= 0 then raw - 1
    else raw
  }.ensuring(result => bins.width != 1 || result != 0)

  def index(bins: Bins, year: BigInt): BigInt = {
    if year == 0 || year < bins.lowest || bins.highest < year then BigInt(-1)
    else
      val missing = if bins.width == 1 && bins.lowest < 0 && year > 0 then BigInt(1) else BigInt(0)
      (year - first(bins)) / bins.width - missing
  }.ensuring(result =>
    (result == -1) == (year == 0 || year < bins.lowest || bins.highest < year) && (result == -1 || (
      0 <= result && result < count(bins) && start(bins, result) <= year && year <= end(bins, result)
    ))
  )

  def holds(bins: Bins, index: BigInt, year: BigInt): Boolean = {
    year != 0 && start(bins, index) <= year && year <= end(bins, index)
  }.ensuring(result =>
    (year != 0 || !result) &&
      (year == 0 || year < bins.lowest || bins.highest < year || result == (index == Bins.index(bins, year)))
  )
