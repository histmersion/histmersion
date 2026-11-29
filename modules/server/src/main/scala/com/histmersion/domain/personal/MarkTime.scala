package com.histmersion
package domain.personal

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.{Instant, ZoneOffset}
import com.histmersion.lint.{tolerated, LintRule}

type MarkTime = MarkTime.T

object MarkTime extends Newtype[Instant, Pure]:
  type Iso = Iso.T
  object Iso extends Newtype[String, Pure]

  private val Format = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSS'Z'").withZone(ZoneOffset.UTC)

  def at(instant: Instant): MarkTime = MarkTime(instant.truncatedTo(ChronoUnit.MICROS))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def parse(iso: Iso): MarkTime = at(Instant.parse(iso.value))

  extension (t: MarkTime)
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def iso: Iso = Iso(Format.format(t.value))
    def instant: Instant = t.value
