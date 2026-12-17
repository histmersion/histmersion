package com.histmersion
package util.data.checks

import api.data.checks.Lint
import api.kernel.Markdown
import domain.kernel.problem.Problems
import operations.registry.Caller

trait Subjects:
  def article(slug: Lint.Subject, repair: Lint.Repair, caller: Caller): Either[Problems, Markdown]
  def source(citekey: Lint.Subject, repair: Lint.Repair, caller: Caller): Either[Problems, Markdown]
