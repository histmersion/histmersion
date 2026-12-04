package spike.nulls

import com.augustnagro.magnum.{sql, DbCodec, Frag}
import hearth.kindlings.jsoniterderivation.JsoniterConfig
import hearth.kindlings.optics.syntax.*
import hearth.kindlings.sconfigderivation.ConfigReader
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.all.*
import io.scalaland.chimney.dsl.*

given JsoniterConfig = JsoniterConfig.default.withEnumAsStrings

enum Kind derives CanEqual, KindlingsSchema:
  case Book, Article

final case class View(title: String, pages: Int :| Positive, kind: Kind, tags: List[String]) derives KindlingsSchema

final case class Settings(port: Int, url: String, workers: Int :| Positive) derives ConfigReader

final case class Row(title: String, pages: Int, kind: String) derives DbCodec

final case class Draft(title: String, pages: Int)

object Probe:
  def byTitle(title: String): Frag = sql"SELECT title, pages, kind FROM source WHERE title = $title"
  def toDraft(row: Row): Draft = row.into[Draft].transform
  def retitle(draft: Draft, title: String): Draft = draft.modify(_.title).setTo(title)
