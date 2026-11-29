package com.histmersion
package domain.library.sources
import com.histmersion.util.problem.Problem

import com.histmersion.api.checks.{FormatField, FormatIssue}
import com.histmersion.domain.library.Source
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
trait SourceFormatting:
  def issues(summary: Option[Source.Summary], notes: Option[SourceNote.Text]): List[FormatIssue]

  def fix(text: Source.Text, field: FormatField): (Source.Text, List[Source.Text])

  def refusal(issues: List[FormatIssue]): Option[Problem]
