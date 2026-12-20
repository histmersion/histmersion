package com.histmersion
package web.explore

import api.settings.instance.UiConfig
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

type Rows = Rows.T

object Rows extends Newtype[Int, Pure]:
  def configured(rows: UiConfig.Rows): Rows = lift.carried[UiConfig.Rows, Pure](rows)

  extension [A](items: Vector[A]) def firstOf(rows: Rows): Vector[A] = items.take(unwrap(rows))
