package com.histmersion
package domain.personal

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.any.Pure

private[personal] type TargetLabel = TargetLabel.T

private[personal] object TargetLabel extends Newtype[String, Pure]:
  type Label = Label.T
  object Label extends Newtype[String, Pure]

  val MaxChars = 300

  def tidy(raw: Label): Option[TargetLabel] =
    Option(raw).map(_.value.trim.replaceAll("\\s+", " ")).filter(_.nonEmpty).map(t => TargetLabel(t.take(MaxChars)))

  def tidy(raw: Option[Label]): Option[TargetLabel] = raw.flatMap(tidy)
