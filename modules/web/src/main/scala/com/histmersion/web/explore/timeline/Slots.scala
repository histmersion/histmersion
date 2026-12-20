package com.histmersion
package web.explore.timeline

import api.settings.instance.UiConfig
import kernel.Newtype
import web.windows.Px

import io.github.iltotore.iron.constraint.any.Pure

import scala.math.{floor, max}

type Slots = Slots.T

object Slots extends Newtype[Int, Pure]:
  def configured(limit: UiConfig.Limit): Slots = lift.carried[UiConfig.Limit, Pure](limit)

  def across(width: Px, each: Px): Slots =
    val fitting = Fraction.of(part = width, whole = each).share
    carry(max(1, floor(fitting).toInt))

  extension (slots: Slots) private[timeline] def count: Int = unwrap(slots)
