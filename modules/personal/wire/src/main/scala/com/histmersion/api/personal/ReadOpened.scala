package com.histmersion.api.personal

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

final case class ReadOpened(kind: Target.Kind, id: Target.Key, title: Option[Target.Title])
    derives KindlingsJsonValueCodec,
      KindlingsSchema
