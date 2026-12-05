package com.histmersion.api.library.citations

import com.histmersion.api.kernel.WireConfig.Strict.given
import com.histmersion.api.library.Citekey
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

final case class Outgoing(dst: Citekey, kind: Edge.Kind, src: Option[Citekey])
    derives KindlingsJsonValueCodec,
      KindlingsSchema
