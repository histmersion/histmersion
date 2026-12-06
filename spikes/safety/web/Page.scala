package safety.web

import com.raquo.laminar.api.L.*
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import com.github.plokhotnyuk.jsoniter_scala.core.writeToString

final case class Row(name: String) derives KindlingsJsonValueCodec

object Page:
  def view(row: Row): HtmlElement = div(span(writeToString(row)))
