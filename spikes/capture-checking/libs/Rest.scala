package spike.rest

import com.augustnagro.magnum.{sql, DbCodec, Frag}
import hearth.kindlings.optics.syntax.*
import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.all.*
import io.scalaland.chimney.dsl.*
import org.ekrich.config.ConfigFactory

import spike.api.{SourceView, Status}

final case class ServerSettings(port: Int, publicUrl: String, workers: Int :| Positive) derives ConfigReader

object ServerSettings:
  def parse(text: String): Either[String, ServerSettings] =
    summon[ConfigReader[ServerSettings]].from(ConfigFactory.parseString(text).root).left.map(_.toString)

final case class SourceRow(citekey: String, title: String, year: Long, pages: Int) derives DbCodec

final case class Draft(title: String, pages: Int, notes: List[String])

object Rest:
  def byCitekey(citekey: String, from: Long): Frag =
    sql"SELECT citekey, title, year, pages FROM source WHERE citekey = $citekey AND year >= $from"

  def toWire(row: SourceRow): Either[String, SourceView] =
    row.pages.refineEither[Positive].map: pages =>
      row.into[SourceView].withFieldConst(_.pages, pages).withFieldConst(_.status, Status.Current).transform

  def toRow(view: SourceView): SourceRow = view.into[SourceRow].withFieldComputed(_.pages, view => view.pages: Int).transform

  def retitle(draft: Draft, title: String): Draft = draft.modify(_.title).setTo(title)
