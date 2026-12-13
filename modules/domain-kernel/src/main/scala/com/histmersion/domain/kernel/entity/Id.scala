package com.histmersion
package domain.kernel.entity

import kernel.EntityNewtype
import kernel.verified.identity.Uuid7

import io.github.iltotore.iron.constraint.any.Pure

import java.lang.Long as JavaLong
import java.time.Instant
import java.util.UUID

type Id[E] = Id.T[E]

object Id extends EntityNewtype[UUID, Pure]:
  def v7[E](at: Instant, random: Id.Random): Id[E] =
    carry(UUID(Uuid7.high(epochMillis = at.toEpochMilli, randomA = random.high), Uuid7.low(random.low)))

  def of[E](uuid: UUID): Id[E] = carry(uuid)

  final case class Random(high: Long, low: Long) derives CanEqual

  extension [E](id: Id[E])
    def precedes(other: Id[E]): Boolean =
      val high = JavaLong.compareUnsigned(unwrap(id).getMostSignificantBits, unwrap(other).getMostSignificantBits)
      high < 0 || (high == 0 && JavaLong.compareUnsigned(
        unwrap(id).getLeastSignificantBits,
        unwrap(other).getLeastSignificantBits
      ) < 0)

    def createdAt: Instant = Instant.ofEpochMilli(Uuid7.epochMillis(unwrap(id).getMostSignificantBits))
    def isVersion7: Boolean = unwrap(id).version == 7 && unwrap(id).variant == 2
