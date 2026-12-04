package com.histmersion
package domain.library.acquisition

import com.histmersion.plugin.Year
import com.histmersion.plugin.Doi
import com.histmersion.plugin.WorkKey
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}
@tolerated(LintRule.Visibility, "pending G11 (what only its (sub)domain names is package-private)")
final case class RefRow(
    title: Option[RefRow.Title] = None,
    authors: List[RefRow.Authors] = Nil,
    year: Option[Year] = None,
    doi: Option[Doi] = None,
    raw: Option[RefRow.Raw] = None
)

@tolerated(LintRule.Visibility, "pending G11 (what only its (sub)domain names is package-private)")
object RefRow:
  export WorkKey.Title
  type Authors = Authors.T
  object Authors extends Newtype[String, Pure]
  type Raw = Raw.T
  object Raw extends Newtype[String, Pure]
