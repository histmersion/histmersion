package com.histmersion
package util.problem

import io.github.iltotore.iron.constraint.any.Pure

/** What the code before the closed [[Problem]] wrote, while it is brought over case by case. */
object Legacy:

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    def of(thrown: Throwable): Text = Text(thrown.getMessage)
