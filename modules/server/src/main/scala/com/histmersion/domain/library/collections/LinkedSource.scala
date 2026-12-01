package com.histmersion
package domain.library.collections

import com.histmersion.domain.library.Citekey
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.domain.AuthorName
import com.histmersion.lint.{tolerated, LintRule}

final private[collections] case class LinkedSource(
    citekey: Citekey,
    id: LinkedSource.Id,
    title: LinkedSource.Title,
    authors: List[LinkedSource.Authors],
    year: Option[Year]
)

private[collections] object LinkedSource:
  type Id = Id.T
  object Id extends Newtype[String, Pure]
  @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
  type Title = domain.Title
  val Title: domain.Title.type = domain.Title
  @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
  type Authors = AuthorName
  val Authors: AuthorName.type = AuthorName
