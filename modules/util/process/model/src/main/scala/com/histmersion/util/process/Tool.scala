package com.histmersion.util.process

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

type Tool = Tool.T

object Tool extends Newtype[String, Pure]:
  extension (tool: Tool) private[process] def text: String = unwrap(tool)
