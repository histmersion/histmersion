package com.histmersion
package util.log

import domain.kernel.entity.{Id, IdSource}
import kernel.Newtype
import util.log.LogService.Event

import io.github.iltotore.iron.constraint.any.Pure

final case class Trace(id: Id[Trace], label: Option[Trace.Label]) derives CanEqual:
  def subject: Event.Subject = Event.Subject.Request(id)

object Trace:
  def minted(ids: IdSource, label: Option[Label]): Trace = Trace(id = ids.next[Trace](), label = label)

  type Label = Label.T
  object Label extends Newtype[String, Pure]:
    private def longest: Int = 200

    extension (label: Label)
      def present: Option[Label] =
        val trimmed = unwrap(label).trim
        Option.when(trimmed.nonEmpty)(carry(trimmed.take(longest)))
