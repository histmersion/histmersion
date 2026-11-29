package com.histmersion
package web

import com.histmersion.web.ui.CssClass
import io.github.iltotore.iron.constraint.any.Pure

object FadingLayer:
  type Key = Key.T
  object Key extends Newtype[String, Pure]

  final case class Plan(entering: Set[Key], staying: Set[Key], exiting: Set[Key])

  private[web] def plan(before: Set[Key], after: Set[Key]): Plan =
    Plan(entering = after -- before, staying = after & before, exiting = before -- after)

  val fadeIn: CssClass = CssClass("hd-fade-in")
  val fadeOut: CssClass = CssClass("hd-fade-out")
