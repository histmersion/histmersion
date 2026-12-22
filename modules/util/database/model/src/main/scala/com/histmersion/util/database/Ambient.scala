package com.histmersion
package util.database

import domain.kernel.database.SharedScope

final private[database] class Ambient[A]:
  private val slot = ThreadLocal.withInitial[Option[A]](() => None)

  def bound: Option[A] = slot.get()

  def binding[B](value: A)(work: => B): B =
    val outer = slot.get()
    slot.set(Some(value))
    try SharedScope.entered(work)
    finally
      outer match
        case Some(_) => slot.set(outer)
        case None    => slot.remove()
