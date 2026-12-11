package com.histmersion
package api.data.credits

import api.kernel.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

final case class Credits(values: Vector[Credit]) derives KindlingsJsonValueCodec, KindlingsSchema, CanEqual
