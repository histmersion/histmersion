package com.histmersion
package domain.library.ingest
import com.histmersion.util.problem.Problem

import io.github.iltotore.iron.constraint.any.Pure

trait ToolFiles:
  def file(path: ToolFiles.Path): Either[Problem, Option[Upload]]

object ToolFiles:
  type Path = Path.T
  object Path extends Newtype[String, Pure]
