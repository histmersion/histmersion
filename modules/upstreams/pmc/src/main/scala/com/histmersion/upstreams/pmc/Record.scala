package com.histmersion.upstreams.pmc

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromArray, JsonReaderException}
import com.histmersion.plugin.api.{Http, Plugin}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import java.util.Locale

final case class Record(
    pmcid: Record.Pmcid,
    licence: Option[Record.Licence],
    pdf: Option[Record.Copy],
    xml: Option[Record.Copy]
)

object Record:
  type Pmcid = Pmcid.T
  object Pmcid extends Plugin.Value[String]:
    extension (pmcid: Pmcid) def wellFormed: Boolean = pmcid.plain.matches("PMC[0-9]+")

  type Licence = Licence.T
  object Licence extends Plugin.Value[String]

  final case class Copy(key: Copy.Key, md5: Option[Copy.Md5])

  object Copy:
    type Key = Key.T
    object Key extends Plugin.Value[String]

    type Md5 = Md5.T
    object Md5 extends Plugin.Value[String]

    def of(s3: String): Option[Copy] =
      located
        .findFirstMatchIn(s3.trim)
        .flatMap(found =>
          Option(found.group(1))
            .map(key => Copy(Key.of(key), Option(found.group(2)).map(md5 => Md5.of(md5.toLowerCase(Locale.ROOT)))))
        )

    private def located =
      """^s3://[a-z0-9.-]+/(PMC[0-9]+\.[0-9]+/[A-Za-z0-9_-][A-Za-z0-9._-]*)(?:\?md5=([0-9a-fA-F]{32}))?$""".r

  def latest(pmcid: Pmcid, listing: Http.Answer.Body): Option[Version] =
    val key = ("<Key>metadata/" + pmcid.plain + """\.([0-9]+)\.json</Key>""").r
    key
      .findAllMatchIn(String(Array.from(listing.plain), "UTF-8"))
      .flatMap(found => Option(found.group(1)).flatMap(_.toIntOption))
      .maxOption
      .map(Version.of)

  type Version = Version.T
  object Version extends Plugin.Value[Int]

  def read(body: Http.Answer.Body): Either[Plugin.Failure, Option[Record]] =
    parsed(body).flatMap(_.asObject).toRight(Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled)).map { document =>
      def text(name: String): Option[String] = document(name).flatMap(_.asString)
      text("pmcid")
        .map(Pmcid.of)
        .filter(_.wellFormed)
        .map(pmcid =>
          Record(
            pmcid,
            text("license_code").map(Licence.of),
            text("pdf_url").flatMap(Copy.of),
            text("xml_url").flatMap(Copy.of)
          )
        )
    }

  private def parsed(body: Http.Answer.Body): Option[Json] =
    try Some(readFromArray[Json](IArray.genericWrapArray(body.plain).toArray))
    catch case _: JsonReaderException => None
