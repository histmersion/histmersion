package com.histmersion
package pluginresolver

import com.histmersion.util.problem.Problems
import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.all.*

import java.nio.file.Path
import com.histmersion.lint.{tolerated, LintRule}

type RepositoryUrl = RepositoryUrl.T
object RepositoryUrl extends Newtype[String, Match["(https?|file):.+"]]:

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def fromArgument(raw: Resolver.Argument): Either[Problems, RepositoryUrl] =
    val trimmed = (raw).value.trim
    if trimmed.matches("(https?|file):.+") then RepositoryUrl.parse(trimmed)
    else RepositoryUrl.parse(Path.of(trimmed).toAbsolutePath.normalize.toUri.toString)
