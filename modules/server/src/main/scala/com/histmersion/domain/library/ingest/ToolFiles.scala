package com.histmersion
package domain.library.ingest
import com.histmersion.util.problem.Problem

import io.github.iltotore.iron.constraint.any.Pure

/** The files the server itself can see, as the MCP `ingest` tool names one (a path a MODEL chose): confined to
  * `corpus.dir` when that is set. The composition root answers it.
  */
trait ToolFiles:
  def file(path: ToolFiles.Path): Either[Problem, Option[Upload]]

object ToolFiles:
  type Path = Path.T
  object Path extends Newtype[String, Pure]
