package com.histmersion
package web

import com.raquo.laminar.api.L.*

import scala.concurrent.{ExecutionContext, Future}

final class Request[A]:
  private val guard = Latest()
  private val state: Var[Loaded[A]] = Var(Loaded.Idle)

  def signal: Signal[Loaded[A]] = state.signal

  def now: Loaded[A] = state.now()

  def ask(f: => Future[A])(using ExecutionContext): Unit = askThen(f)(_ => ())

  def askThen(f: => Future[A])(k: Loaded[A] => Unit)(using ExecutionContext): Unit =
    val last = state.now().shown
    state.set(Loaded.Loading(last))
    guard.onCurrent(f) { r =>
      val outcome = Loaded.of(r, last)
      state.set(outcome)
      k(outcome)
    }

  def cancel(): Unit = guard.cancel()

  def set(a: A): Unit =
    guard.cancel()
    state.set(Loaded.Ready(a))
