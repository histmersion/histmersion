package safety.library.jsoniterprobe

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}

final case class Row(name: String, year: Long) derives KindlingsJsonValueCodec

object JsoniterProbe:
  def roundTrip(row: Row): Row = readFromString[Row](writeToString(row))
