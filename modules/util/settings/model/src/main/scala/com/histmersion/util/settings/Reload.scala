package com.histmersion.util.settings

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Not
import io.github.iltotore.iron.constraint.numeric.{Negative, Positive}
import java.time.Duration

final case class Reload(watching: Reload.Watching, drain: Reload.Drain)

object Reload:
  enum Watching derives CanEqual:
    case Off
    case On(debounce: Debounce)

  type Debounce = Debounce.T
  object Debounce extends Newtype[Long, Positive]:
    extension (debounce: Debounce) def period: Duration = Duration.ofMillis(unwrap(debounce))

  type Drain = Drain.T
  object Drain extends Newtype[Long, Not[Negative]]:
    extension (drain: Drain) def period: Duration = Duration.ofSeconds(unwrap(drain))
