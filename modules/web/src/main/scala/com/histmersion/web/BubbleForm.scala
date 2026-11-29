package com.histmersion
package web

import org.scalajs.dom

import scala.scalajs.js
import io.github.iltotore.iron.constraint.any.Pure

enum BubbleForm(val cls: BubbleForm.Cls) derives CanEqual:
  case Round extends BubbleForm(BubbleForm.Cls(""))

  case Events extends BubbleForm(BubbleForm.Cls("hd-cluster--events"))

  case WithEvents extends BubbleForm(BubbleForm.Cls("hd-cluster--with-events"))

object BubbleForm:
  type Cls = Cls.T
  object Cls extends Newtype[String, Pure]
