package com.histmersion.upstreams.europepmc

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromArray, JsonReaderException}
import com.histmersion.plugin.api.{Http, Plugin, SourceFetcher}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import java.util.Locale

final case class Hit(pmcid: Option[Hit.Pmcid], pdfs: Vector[Hit.Pdf])

object Hit:
  type Pmcid = Pmcid.T
  object Pmcid extends Plugin.Value[String]

  type Pdf = Pdf.T
  object Pdf extends Plugin.Value[String]

  def read(doi: SourceFetcher.Work.Doi, body: Http.Answer.Body): Either[Plugin.Failure, Option[Hit]] =
    parsed(body).flatMap(_.asObject).toRight(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled)).map { document =>
      val wanted = normalized(doi.plain)
      document("resultList")
        .flatMap(_.asObject)
        .flatMap(_("result"))
        .flatMap(_.asArray)
        .getOrElse(Vector.empty)
        .flatMap(_.asObject)
        .find(result => result("doi").flatMap(_.asString).map(normalized).contains(wanted))
        .map(result =>
          Hit(
            result("pmcid")
              .flatMap(_.asString)
              .map(_.trim.toUpperCase(Locale.ROOT))
              .filter(_.matches("PMC[0-9]+"))
              .map(Pmcid.of),
            result("fullTextUrlList")
              .flatMap(_.asObject)
              .flatMap(_("fullTextUrl"))
              .flatMap(_.asArray)
              .getOrElse(Vector.empty)
              .flatMap(freePdf)
              .distinct
              .map(Pdf.of)
          )
        )
    }

  private def freePdf(link: Json): Option[String] =
    link.asObject.flatMap { fields =>
      def text(name: String): Option[String] = fields(name).flatMap(_.asString)
      val pdf = text("documentStyle").exists(_.equalsIgnoreCase("pdf"))
      val free =
        text("availabilityCode").map(_.trim.toUpperCase(Locale.ROOT)).exists(code => code == "OA" || code == "F")
      if pdf && free then text("url").filter(_.startsWith("http")) else None
    }

  private def normalized(doi: String): String =
    val lowered = doi.trim.toLowerCase(Locale.ROOT)
    val resolver = "doi.org/"
    val at = lowered.indexOf(resolver)
    if lowered.startsWith("http") && at >= 0 then lowered.drop(at + resolver.length)
    else lowered.stripPrefix("doi:")

  private def parsed(body: Http.Answer.Body): Option[Json] =
    try Some(readFromArray[Json](IArray.genericWrapArray(body.plain).toArray))
    catch case _: JsonReaderException => None
