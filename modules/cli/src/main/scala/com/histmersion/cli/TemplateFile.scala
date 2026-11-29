package com.histmersion
package cli

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.any.Pure

final case class TemplateFile(path: TemplateFile.Path, content: TemplateFile.Content)

object TemplateFile:
  type Path = Path.T
  object Path extends Newtype[String, Pure]
  type Content = Content.T
  object Content extends Newtype[String, Pure]
