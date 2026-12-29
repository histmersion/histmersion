package com.histmersion
package web.explore

import api.settings.instance.UiConfig
import kernel.Newtype

import com.raquo.laminar.api.L.EventStream
import io.github.iltotore.iron.constraint.any.Pure

import scala.math.{max, round}

type Delay = Delay.T

object Delay extends Newtype[Int, Pure]:
  def configured(millis: UiConfig.Millis): Delay = lift.carried[UiConfig.Millis, Pure](millis)

  def seconds(interval: UiConfig.Interval): Delay = Delay.this.carry(Seconds.millis(Seconds.of(interval)))

  def polling(interval: UiConfig.Seconds): Delay = carry(WholeSeconds.millis(interval))

  extension [A](stream: EventStream[A]) def settled(delay: Delay): EventStream[A] = stream.debounce(unwrap(delay))

  extension (delay: Delay)
    def faster(factor: Double): Delay = carry(max(1L, round(unwrap(delay) / factor.max(0.01))).toInt)
    def millis: Int = unwrap(delay)

  def ticking(delay: Delay): EventStream[Int] = EventStream.periodic(unwrap(delay))

  private object WholeSeconds extends Newtype[Int, Pure]:
    def millis(interval: UiConfig.Seconds): Int =
      max(1, unwrap(lift.carried[UiConfig.Seconds, Pure](interval))) * 1000

  private type Seconds = Seconds.T

  private object Seconds extends Newtype[Double, Pure]:
    def of(interval: UiConfig.Interval): Seconds = lift.carried[UiConfig.Interval, Pure](interval)

    def millis(seconds: Seconds): Int = max(1L, round(unwrap(seconds) * 1000)).toInt
