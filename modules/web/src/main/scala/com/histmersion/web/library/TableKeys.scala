package com.histmersion
package web.library

object TableKeys:

  def delta(key: String): Option[Int] = key match
    case "ArrowDown" => Some(1)
    case "ArrowUp"   => Some(-1)
    case _           => None

  def step(rows: List[TableRow.Key], current: Option[TableRow.Key], delta: Int): Option[TableRow.Key] =
    if rows.isEmpty then None
    else
      current.map(rows.indexOf).filter(_ >= 0) match
        case Some(i) => Some(rows(math.max(0, math.min(rows.size - 1, i + delta))))
        case None    => Some(if delta >= 0 then rows.head else rows.last)
