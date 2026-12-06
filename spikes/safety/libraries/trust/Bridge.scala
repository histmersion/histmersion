package safety.library.bridge

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import scala.caps.assumeSafe

@assumeSafe
object Bridge:
  inline def codec[A]: KindlingsJsonValueCodec[A] = KindlingsJsonValueCodec.derived[A]
  inline def schema[A]: KindlingsSchema[A] = KindlingsSchema.derived[A]
