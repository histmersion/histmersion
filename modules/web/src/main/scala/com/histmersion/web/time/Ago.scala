package com.histmersion
package web.time

import java.time.{Clock, Duration, Instant, ZoneOffset}

final case class Ago(phrase: String)

object Ago:
  private def fortnight: Duration = Duration.ofDays(14)

  def between(past: Instant, now: Instant): Ago =
    val elapsed = if now.isBefore(past) then Duration.ZERO else Duration.between(past, now)
    def counted(units: Long, one: String): Ago = Ago(s"$units $one${if units == 1 then "" else "s"} ago")
    if elapsed.compareTo(Duration.ofMinutes(1)) < 0 then Ago("just now")
    else if elapsed.compareTo(Duration.ofHours(1)) < 0 then counted(elapsed.toMinutes, "minute")
    else if elapsed.compareTo(Duration.ofDays(1)) < 0 then counted(elapsed.toHours, "hour")
    else if elapsed.compareTo(fortnight) < 0 then counted(elapsed.toDays, "day")
    else Ago(past.atOffset(ZoneOffset.UTC).toLocalDate.toString)

  def since(past: Instant, clock: Clock): Ago = between(past = past, now = clock.instant())
