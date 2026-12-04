package com.histmersion.domain.personal

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import java.time.{Clock, Instant}
import java.time.temporal.ChronoUnit

object Personal:
  type Owner = Owner.T
  object Owner extends Newtype[String, Pure]

  type Time = Time.T
  object Time extends Newtype[Instant, Pure]:
    private[personal] def of(clock: Clock): Time = carry(clock.instant().truncatedTo(ChronoUnit.MICROS))
