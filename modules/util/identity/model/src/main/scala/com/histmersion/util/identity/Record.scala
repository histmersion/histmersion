package com.histmersion.util.identity

import com.histmersion.domain.kernel.database.ReadTx
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.Problems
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

  final case class Fates(redirects: Map[Id[Record], Id[Record]], tombstones: Map[Id[Record], Referable.Removed])

  object Fates:
    def none: Fates = Fates(redirects = Map.empty, tombstones = Map.empty)

    private[identity] def hops: Int = 16

  trait Repository:
    def fates(uids: Set[Id[Record]])(using ReadTx): Either[Problems, Fates]
