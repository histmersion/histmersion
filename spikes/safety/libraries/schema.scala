package safety.library.schemaprobe

import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import hearth.kindlings.jsoniterderivation.JsoniterConfig

given JsoniterConfig = JsoniterConfig.default

final case class Row(name: String, year: Long) derives KindlingsSchema

object SchemaProbe:
  def schema: sttp.tapir.Schema[Row] = summon[KindlingsSchema[Row]].schema
