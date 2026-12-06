package safety.library.trusteduse

import safety.library.bridge.Bridge

final case class Row(name: String, year: Long)

object Use:
  def codec: hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec[Row] = Bridge.codec[Row]
  def schema: hearth.kindlings.tapirschemaderivation.KindlingsSchema[Row] = Bridge.schema[Row]
