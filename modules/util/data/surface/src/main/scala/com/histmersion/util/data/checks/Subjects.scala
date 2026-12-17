package com.histmersion
package util.data.checks

import api.data.checks.Lint
import api.kernel.Markdown
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems

trait Subjects:
  def article(slug: Lint.Subject, repair: Lint.Repair, principal: Principal): Either[Problems, Markdown]
  def source(citekey: Lint.Subject, repair: Lint.Repair, principal: Principal): Either[Problems, Markdown]
