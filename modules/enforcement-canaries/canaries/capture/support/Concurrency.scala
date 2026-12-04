package com.histmersion.canary.capability

import scala.caps.SharedCapability

final class Scope extends SharedCapability

final class Fork[A](value: A):
  def join(): A = value

object Concurrency:
  def supervised[A](body: Scope ?=> A): A = body(using Scope())

  def fork[A](body: => A)(using scope: Scope): Fork[A]^{scope} = Fork(body)
