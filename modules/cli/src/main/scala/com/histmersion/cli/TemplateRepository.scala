package com.histmersion
package cli

import io.github.iltotore.iron.*
import com.histmersion.lint.{tolerated, LintRule}

enum TemplateRepository:
  case MavenLocal

  case Remote(repository: PluginRepository)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def directive: String = this match
    case MavenLocal   => "m2Local"
    case Remote(repo) => repo.value
