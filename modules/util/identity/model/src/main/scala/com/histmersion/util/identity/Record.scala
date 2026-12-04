package com.histmersion.util.identity

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import java.time.{Clock, Instant}
import java.time.temporal.ChronoUnit

sealed trait Record

object Record:
  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]

  type Time = Time.T
  object Time extends Newtype[Instant, Pure]:
    private[identity] def of(clock: Clock): Time = carry(clock.instant().truncatedTo(ChronoUnit.MICROS))
