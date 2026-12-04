package com.histmersion.domain.library.canary

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import java.time.Instant

type Moment = Moment.T
object Moment extends Newtype[Instant, Pure]
