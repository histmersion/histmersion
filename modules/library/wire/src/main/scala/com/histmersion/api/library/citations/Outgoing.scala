package com.histmersion
package api.library.citations

import api.library.Citekey
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.Strict.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

final case class Outgoing(dst: Citekey, kind: Edge.Kind, src: Option[Citekey])
    derives KindlingsJsonValueCodec,
      KindlingsSchema
