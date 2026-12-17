package com.histmersion
package api.library.sources

import api.kernel.creator.Creation
import api.library.Citekey
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.Strict.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

final case class Rename(newCitekey: Citekey, createdBy: Option[Creation.By], via: Option[Creation.Via])
    derives KindlingsJsonValueCodec,
      KindlingsSchema
