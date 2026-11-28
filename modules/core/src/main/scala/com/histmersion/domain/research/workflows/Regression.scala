package com.histmersion
package domain.research.workflows

import hearth.kindlings.optics.syntax.*
import com.histmersion.lint.tolerated
import com.histmersion.lint.LintRule
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.domain.research.workflows.Finding
import com.histmersion.Newtype
import Regression.Rationale

final case class Regression(id: Regression.Id, why: Rationale):
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def line: String = s"$id (closed): $why"

object Regression:

  type Rationale = Rationale.T
  object Rationale extends Newtype[String, Pure]

  export Finding.Id
