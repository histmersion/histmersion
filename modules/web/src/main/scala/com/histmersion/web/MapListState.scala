package com.histmersion
package web

import com.raquo.laminar.api.L.*

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import io.github.iltotore.iron.constraint.any.Pure

final case class MapListState(rows: List[MapListRow], total: MapListState.Total, note: MapListState.Note)

object MapListState:
  type Total = Total.T
  object Total extends Newtype[Int, Pure]
  type Note = Note.T
  object Note extends Newtype[String, Pure]
