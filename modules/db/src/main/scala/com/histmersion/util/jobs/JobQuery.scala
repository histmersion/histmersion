package com.histmersion
package util.jobs

import io.github.iltotore.iron.constraint.any.Pure

final case class JobQuery(
    status: List[JobQuery.Status] = Nil,
    kinds: List[JobQuery.Kinds] = Nil,
    since: Option[java.time.Instant] = None,
    until: Option[java.time.Instant] = None,
    q: Option[JobQuery.Q] = None
)

object JobQuery:
  type Status = Status.T
  object Status extends Newtype[String, Pure]
  type Kinds = Kinds.T
  object Kinds extends Newtype[String, Pure]
  type Q = Q.T
  object Q extends Newtype[String, Pure]
