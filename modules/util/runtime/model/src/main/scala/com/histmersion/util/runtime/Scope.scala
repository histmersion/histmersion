package com.histmersion.util.runtime

import com.histmersion.domain.kernel.database.ReadTx
import ox.{fork as forked, supervised as structured, Ox}
import scala.caps.SharedCapability
import scala.util.NotGiven

final class Scope private[runtime] (ox: Ox) extends SharedCapability:
  private[runtime] def started[A](body: => A): Fork[A]^{this} = Fork(forked(body)(using ox))

  def lending[A](library: Ox ?-> A): A = library(using ox)

object Scope:
  def supervised[A](body: Scope ?-> A): A = structured(body(using Scope(summon[Ox])))

  def fork[A](body: => A)(using scope: Scope, outsideTransaction: NotGiven[ReadTx]): Fork[A]^{scope} =
    scope.started(body)
