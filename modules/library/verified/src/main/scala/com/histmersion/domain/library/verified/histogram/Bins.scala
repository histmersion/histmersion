package com.histmersion
package domain.library.verified.histogram

import stainless.lang.{None, Option, Some}
import stainless.lang.StaticChecks.*

final case class Bins private (lowest: BigInt, highest: BigInt, width: BigInt):
  require(lowest <= highest && width >= 1)

object Bins:
  def of(from: BigInt, to: BigInt, width: BigInt): Option[Bins] = {
    if width < 1 then None[Bins]()
    else if from <= to then Some(new Bins(lowest = from, highest = to, width = width))
    else Some(new Bins(lowest = to, highest = from, width = width))
  }.ensuring(result =>
    result.isDefined == (width >= 1) && (result.isEmpty || (
      result.get.width == width &&
        (result.get.lowest == from || result.get.lowest == to) &&
        (result.get.highest == from || result.get.highest == to)
    ))
  )

  def spanning(from: BigInt, to: BigInt, width: BigInt): Bins = {
    val positive = if width < 1 then BigInt(1) else width
    if from <= to then new Bins(lowest = from, highest = to, width = positive)
    else new Bins(lowest = to, highest = from, width = positive)
  }.ensuring(result =>
    result.width == (if width < 1 then BigInt(1) else width) &&
      (result.lowest == from || result.lowest == to) &&
      (result.highest == from || result.highest == to)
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
    (bins.highest - first(bins)) / bins.width + 1
  }.ensuring(result => result >= 1 && start(bins, result - 1) <= bins.highest && bins.highest <= end(bins, result - 1))

  def start(bins: Bins, index: BigInt): BigInt = {
    first(bins) + index * bins.width
  }.ensuring(result => result == first(bins) + index * bins.width)

  def end(bins: Bins, index: BigInt): BigInt = {
    start(bins, index) + bins.width - 1
  }.ensuring(result => start(bins, index) <= result && result + 1 == start(bins, index + 1))

  def index(bins: Bins, year: BigInt): BigInt = {
    if year < bins.lowest || bins.highest < year then BigInt(-1) else (year - first(bins)) / bins.width
  }.ensuring(result =>
    (result == -1) == (year < bins.lowest || bins.highest < year) && (result == -1 || (
      0 <= result && result < count(bins) && start(bins, result) <= year && year <= end(bins, result)
    ))
  )

  def holds(bins: Bins, index: BigInt, year: BigInt): Boolean = {
    start(bins, index) <= year && year <= end(bins, index)
  }.ensuring(result => year < bins.lowest || bins.highest < year || result == (index == Bins.index(bins, year)))
