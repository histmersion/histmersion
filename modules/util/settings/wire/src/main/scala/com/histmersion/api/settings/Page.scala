package com.histmersion.api.settings

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

final case class Page(sections: Vector[Page.Section]) derives KindlingsJsonValueCodec, KindlingsSchema

object Page:
  final case class Section(id: Field.Section, doc: Field.Doc, fields: Vector[Field])
      derives KindlingsJsonValueCodec,
        KindlingsSchema
