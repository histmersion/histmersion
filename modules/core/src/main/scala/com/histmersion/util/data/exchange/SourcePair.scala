package com.histmersion
package util.data.exchange

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.TwoCases

@tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
final case class SourcePair(
    right: com.histmersion.api.exchange.Bundle.Source,
    left: com.histmersion.api.exchange.Bundle.Source,
    gate: Option[SourcePair.Gate],
    byKey: SourcePair.ByKey,
    basis: SourcePair.Basis
)

object SourcePair:
  type Gate = Gate.T
  object Gate extends Newtype[String, Pure]
  enum ByKey derives CanEqual:
    case ByKey, ByMatch
  object ByKey extends TwoCases[ByKey]:
    extension (byKey: ByKey) def byKey: Boolean = byKey == ByKey
  type Basis = Basis.T
  object Basis extends Newtype[String, Pure]
