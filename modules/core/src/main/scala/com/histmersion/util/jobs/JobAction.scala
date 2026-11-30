package com.histmersion
package util.jobs

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Prefix, "pending G9 (namespaces, not prefixes)")
enum JobAction(val wire: JobAction.Wire):
  case Pause extends JobAction(JobAction.Wire("pause"))
  case Resume extends JobAction(JobAction.Wire("resume"))
  case Cancel extends JobAction(JobAction.Wire("cancel"))

object JobAction:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def parse(s: Wire): Option[JobAction] = values.find(_.wire == Wire(s.value.trim.toLowerCase(java.util.Locale.ROOT)))
