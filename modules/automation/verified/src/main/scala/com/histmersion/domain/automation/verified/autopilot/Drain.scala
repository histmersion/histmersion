package com.histmersion
package domain.automation.verified.autopilot

import stainless.lang.StaticChecks.*

final case class Drain(draining: Boolean, drained: Boolean)

object Drain:
  def admits(drain: Drain): Boolean = {
    !drain.draining
  }.ensuring(result => result == !drain.draining)

  def records(drain: Drain, queued: BigInt, running: BigInt): Boolean = {
    drain.draining && !drain.drained && queued <= 0 && running <= 0
  }.ensuring(result => !result || drain.draining && !drain.drained)

  def after(drain: Drain, queued: BigInt, running: BigInt): Drain = {
    if records(drain = drain, queued = queued, running = running) then Drain(draining = true, drained = true) else drain
  }.ensuring(result =>
    result.draining == drain.draining && (result.drained == (drain.drained || drain.draining && queued <= 0 && running <= 0))
  )

  def recordedOnce(drain: Drain, queued: BigInt, running: BigInt): Boolean = {
    val once = after(drain = drain, queued = queued, running = running)
    !records(drain = once, queued = queued, running = running)
  }.ensuring(result => result)

  def drainingAdmitsNothing(drained: Boolean): Boolean = {
    !admits(Drain(draining = true, drained = drained))
  }.ensuring(result => result)
