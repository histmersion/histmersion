package com.histmersion
package web.explore.results

import api.kernel.time.Year

final case class Tally(shown: Int, total: Int, noun: Tally.Noun) derives CanEqual:
  def line(extras: Vector[String]): String =
    val counted = noun.counted(total)
    val head =
      if total <= 0 then s"no ${noun.many}"
      else if shown < total then s"showing 1–$shown of $counted"
      else counted
    (head +: extras.filter(_.nonEmpty)).mkString(" · ")

  def left: Int = (total - shown).max(0)

  def more(page: Int): Option[String] =
    Option.when(left > 0)(s"show ${page.min(left).max(1)} more ($left left)")

object Tally:
  enum Noun(val one: String, val many: String) derives CanEqual:
    case Source extends Noun("source", "sources")
    case Article extends Noun("article", "articles")
    case Event extends Noun("event", "events")
    case Place extends Noun("place", "places")
    case Picture extends Noun("picture", "pictures")

    def counted(count: Int): String = if count == 1 then s"1 $one" else s"$count $many"

  def span(from: Option[Year], to: Option[Year]): String =
    if from.isEmpty && to.isEmpty then ""
    else s"${from.fold("…")(_.reckoned)} → ${to.fold("…")(_.reckoned)}"
