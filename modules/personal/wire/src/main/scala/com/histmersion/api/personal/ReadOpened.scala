package com.histmersion
package api.personal

import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

final case class ReadOpened(kind: Target.Kind, id: Target.Key, title: Option[Target.Title])
    derives KindlingsJsonValueCodec,
      KindlingsSchema
