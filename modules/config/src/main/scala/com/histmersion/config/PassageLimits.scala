package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.LibrarySources)
final case class PassageLimits(
    limit: PassageLimits.Limit,
    maxLimit: PassageLimits.MaxLimit,
    context: PassageLimits.Context,
    maxContext: PassageLimits.MaxContext,
    maxMatches: PassageLimits.MaxMatches,
    regexTimeoutMs: PassageLimits.RegexTimeoutMs
) derives ConfigReader:
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def limitOf(requested: Option[PassageLimits.Limit]): PassageLimits.Limit =
    PassageLimits.Limit(
      requested.map(_.value).filter(_ > 0).getOrElse(limit.value).max(1).min(math.max(1, maxLimit.value))
    )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def contextOf(requested: Option[PassageLimits.Context]): PassageLimits.Context =
    PassageLimits.Context(
      requested.map(_.value).filter(_ >= 0).getOrElse(context.value).max(0).min(math.max(0, maxContext.value))
    )

object PassageLimits:

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]
  type MaxLimit = MaxLimit.T
  object MaxLimit extends Newtype[Int, Pure]
  type Context = Context.T
  object Context extends Newtype[Int, Pure]
  type MaxContext = MaxContext.T
  object MaxContext extends Newtype[Int, Pure]
  type MaxMatches = MaxMatches.T
  object MaxMatches extends Newtype[Int, Pure]
  type RegexTimeoutMs = RegexTimeoutMs.T
  object RegexTimeoutMs extends Newtype[Int, Pure]
