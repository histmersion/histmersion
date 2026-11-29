package com.histmersion
package util.problem

import io.github.iltotore.iron.constraint.any.Pure

object Legacy:

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    def of(thrown: Throwable): Text = Text(thrown.getMessage)
