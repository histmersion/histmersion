package com.histmersion
package web

import com.raquo.laminar.api.L.*
import org.scalajs.dom
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

enum PageWidth(val wire: PageWidth.Wire, val label: PageWidth.Label) derives CanEqual:
  case Reading extends PageWidth(PageWidth.Wire("reading"), PageWidth.Label("Reading width"))
  case Wide extends PageWidth(PageWidth.Wire("wide"), PageWidth.Label("Page wide"))

object PageWidth:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]
  type Label = Label.T
  object Label extends Newtype[String, Pure]:
    given Display[T] = Display(_.value)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def fromWire(s: Wire): PageWidth =
    values.find(_.wire.value == Option(s).fold("")(_.value.trim.toLowerCase(java.util.Locale.ROOT))).getOrElse(Reading)
