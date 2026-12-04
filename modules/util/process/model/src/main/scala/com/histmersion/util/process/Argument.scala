package com.histmersion.util.process

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

type Argument = Argument.T

object Argument extends Newtype[String, Pure]:
  extension (argument: Argument) private[process] def text: String = unwrap(argument)
