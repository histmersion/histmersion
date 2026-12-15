package com.histmersion
package api.settings.instance

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Info(name: Info.Name, version: Info.Version) derives KindlingsJsonValueCodec, KindlingsSchema

object Info:
  type Name = Name.T
  object Name extends Newtype[String, Pure]

  type Version = Version.T
  object Version extends Newtype[String, Pure]
