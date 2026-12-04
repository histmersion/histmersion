package com.histmersion.api.settings.instance

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Info(name: Info.Name, version: Info.Version) derives KindlingsJsonValueCodec, KindlingsSchema

object Info:
  type Name = Name.T
  object Name extends Newtype[String, Pure]

  type Version = Version.T
  object Version extends Newtype[String, Pure]
