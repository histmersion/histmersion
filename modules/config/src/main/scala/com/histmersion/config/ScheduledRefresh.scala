package com.histmersion
package config

import com.histmersion.util.problem.Problem
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.Config)
enum ScheduledRefresh:
  case Off
  case Every(interval: RefreshIntervalMinutes)

object ScheduledRefresh:

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def fromMinutes(minutes: Minutes): Either[Problem, ScheduledRefresh] =
    if minutes.value == 0 then Right(Off)
    else
      RefreshIntervalMinutes
        .checked(minutes.value)
        .map(Every(_))
        .left
        .map(Problem.Invalid.malformed)
