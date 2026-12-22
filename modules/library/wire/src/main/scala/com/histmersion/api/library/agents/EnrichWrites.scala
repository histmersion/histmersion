package com.histmersion
package api.library.agents

import api.library.Citekey
import api.library.acquisition.Worklist
import kernel.boundary.json.NewtypeJson.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

object EnrichWrites:
  final case class Fulfil(item: Worklist.Id, fulfilledBy: Citekey) derives KindlingsJsonValueCodec, KindlingsSchema
