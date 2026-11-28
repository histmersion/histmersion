package com.histmersion
package domain.research.workflows

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.Newtype

final case class Excerpt(heading: Option[Excerpt.Heading], text: Excerpt.Text)

object Excerpt:
  type Heading = Heading.T
  object Heading extends Newtype[String, Pure]
  type Text = Text.T
  object Text extends Newtype[String, Pure]
