package com.histmersion
package util.time

import java.time.{Instant, LocalDate, ZoneOffset}

object TimeEquality:
  given dayEquality: CanEqual[LocalDate, LocalDate] = CanEqual.derived
  given instantEquality: CanEqual[Instant, Instant] = CanEqual.derived
  given offsetEquality: CanEqual[ZoneOffset, ZoneOffset] = CanEqual.derived
