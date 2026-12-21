package com.histmersion
package util.runtime

import java.time.{Instant, ZoneId, ZoneOffset}

object Startup:
  enum Refused derives CanEqual:
    case TimeZones

  def onMain[A](body: => A): A =
    val thread = Thread.currentThread()
    if thread.isVirtual || thread.getName != "main" then
      throw IllegalStateException("configuration must be loaded eagerly on the main platform thread")
    body

  def timeZones: Either[Refused, Unit] =
    val winter = Instant.parse("2026-01-15T12:00:00Z")
    val summer = Instant.parse("2026-07-15T12:00:00Z")
    val verified = Vector(
      ("Europe/Warsaw", "+01:00", "+02:00"),
      ("America/New_York", "-05:00", "-04:00"),
      ("Asia/Kathmandu", "+05:45", "+05:45")
    ).forall { (name, cold, warm) =>
      val rules = ZoneId.of(name).getRules
      rules.getOffset(winter).getTotalSeconds == ZoneOffset.of(cold).getTotalSeconds &&
      rules.getOffset(summer).getTotalSeconds == ZoneOffset.of(warm).getTotalSeconds
    }

    Either.cond(verified, (), Refused.TimeZones)
