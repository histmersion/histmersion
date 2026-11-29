package com.histmersion
package util.jobs

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.util.database.WritePermit
import com.histmersion.domain.Creator

trait Quiescent:

  def name: Quiescent.Name

  def quiesce(): Unit

  def busy: Vector[Quiescent.Busy]

  def restored()(using WritePermit)(using Creator.New): Unit

  def resume(): Unit

object Quiescent:
  type Name = Name.T
  object Name extends Newtype[String, Pure]

  type Busy = Busy.T
  object Busy extends Newtype[String, Pure]
