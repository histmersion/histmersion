package spike.api

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonValueCodec}
import hearth.kindlings.jsoniterderivation.{JsoniterConfig, KindlingsJsonValueCodec}
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.all.*
import sttp.tapir.*
import sttp.tapir.json.jsoniter.*

given JsoniterConfig = JsoniterConfig.default.withEnumAsStrings

enum Status derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
  case Current, Contested, Retracted

final case class SourceView(citekey: String, title: String, year: Long, pages: Int :| Positive, status: Status)
    derives CanEqual,
      KindlingsJsonValueCodec,
      KindlingsSchema

object SourceView:
  given JsonValueCodec[SourceView] = summon[KindlingsJsonValueCodec[SourceView]]
  given Schema[SourceView] = summon[KindlingsSchema[SourceView]].schema

  val get: PublicEndpoint[String, String, SourceView, Any] =
    endpoint.get.in("sources" / path[String]("citekey")).errorOut(stringBody).out(jsonBody[SourceView])

  def roundTrip(view: SourceView): SourceView = readFromString[SourceView](writeToString(view))
