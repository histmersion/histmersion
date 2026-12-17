package com.histmersion
package api.automation.worklists

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.Strict.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class QueueImport(text: QueueImport.Text, replace: Option[QueueImport.Replace])
    derives KindlingsJsonValueCodec,
      KindlingsSchema

object QueueImport:
  type Text = Text.T
  object Text extends Newtype[String, Pure]

  type Replace = Replace.T
  object Replace extends Newtype[Boolean, Pure]
