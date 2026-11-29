package com.histmersion
package web.library
import com.histmersion.util.problem.Problem

import com.histmersion.api.Offset
import com.histmersion.api.RowCount
import com.histmersion.web.ErrorLine
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
final case class ListPage[Row](
    rows: List[Row] = Nil,
    offset: Offset = Offset(0),
    total: RowCount = RowCount(0),
    loaded: Boolean = false,
    loading: Boolean = false,
    error: Option[Problem] = None
):

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def hasPrevious: Boolean = offset.value > 0
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def hasNext: Boolean = offset.value + rows.size < total.value

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def previousOffset(size: Int): Offset = Offset(math.max(0, offset.value - size))
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def nextOffset(size: Int): Offset = Offset(offset.value + size)

object ListPage:
  def grouped(n: Int): String =
    val digits = math.abs(n.toLong).toString
    val head = digits.length % 3
    val groups = (if head > 0 then List(digits.take(head)) else Nil) ++ digits.drop(head).grouped(3).toList
    (if n < 0 then "-" else "") + groups.mkString(",")

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G44PlainDef, "pending G1 (the parameter takes the newtype, not its raw value)")
  def rangeLine(p: ListPage[?], noun: String): String =
    if !p.loaded then "Loading…"
    else if p.total.value == 0 || p.rows.isEmpty then s"No $noun"
    else s"${grouped(p.offset.value + 1)}–${grouped(p.offset.value + p.rows.size)} of ${grouped(p.total.value)}"
