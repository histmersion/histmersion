package com.histmersion
package domain.kernel.database

final class SharedScope private ():
  private val opened = ThreadLocal.withInitial[Boolean](() => false)

  private def entered[A](work: => A): A =
    val outer = opened.get()
    opened.set(true)
    try work
    finally if outer then opened.set(true) else opened.remove()

  private def isEntered: Boolean = opened.get()

object SharedScope:
  private val threads = new SharedScope()

  def entered[A](work: => A): A = threads.entered(work)

  def isEntered: Boolean = threads.isEntered

  def refuseFork(): Unit =
    if isEntered then throw IllegalStateException("a fork cannot run inside a shared transaction")
