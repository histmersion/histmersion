package com.histmersion
package web.library

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.math.{abs, max}

final case class ListRange(offset: ListRange.Position, shown: Int, total: ListRange.Position):
  def line(noun: String): String =
    val first = ListRange.Position.number(offset)
    val all = ListRange.Position.number(total)
    if all == 0 || shown == 0 then s"No $noun"
    else s"${ListRange.grouped(first + 1)}–${ListRange.grouped(first + shown)} of ${ListRange.grouped(all)}"

  def hasPrevious: Boolean = ListRange.Position.number(offset) > 0

object ListRange:
  type Position = Position.T
  object Position extends Newtype[Int, Pure]:
    def of(number: Int): Position = carry(max(0, number))
    def number(position: Position): Int = unwrap(position)
    def sum(left: Position, right: Position): Position = carry(unwrap(left) + unwrap(right))

  def grouped(n: Int): String =
    val digits = abs(n.toLong).toString
    val head = digits.length % 3
    val groups = (if head > 0 then Vector(digits.take(head)) else Vector.empty) ++ digits.drop(head).grouped(3).toVector
    (if n < 0 then "-" else "") + groups.mkString(",")

  def groupedCount(position: Position): String = grouped(Position.number(position))
