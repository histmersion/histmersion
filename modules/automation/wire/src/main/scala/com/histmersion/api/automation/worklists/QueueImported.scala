package com.histmersion
package api.automation.worklists

import api.kernel.Markdown
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class QueueImported(
    list: QueueImported.List,
    items: QueueImported.Count,
    notes: QueueImported.Count,
    replaced: QueueImported.Count
) derives KindlingsJsonValueCodec,
      KindlingsSchema:
  def markdown: Markdown = Markdown.lines(
    Vector(s"${list.shown}: ${items.shown} item(s), ${notes.shown} note block(s), ${replaced.shown} replaced")
  )

object QueueImported:
  type List = List.T
  object List extends Newtype[String, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]
