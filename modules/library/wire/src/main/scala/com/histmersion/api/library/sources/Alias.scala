package com.histmersion
package api.library.sources

import api.library.Citekey
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

final case class Alias(alias: Citekey, citekey: Citekey) derives KindlingsJsonValueCodec, KindlingsSchema
