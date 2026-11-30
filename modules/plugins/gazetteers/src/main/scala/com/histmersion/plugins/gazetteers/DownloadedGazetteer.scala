package com.histmersion
package plugins.gazetteers
import com.histmersion.util.problem.Text.sentence
import com.histmersion.util.json.RawJson
import com.histmersion.util.json.RawJson.*
import com.histmersion.util.json.JsonCodec.given
import hearth.kindlings.jsoniterjson.JsonObject
import com.histmersion.util.problem.{External, Problem}

import com.histmersion.plugin.*

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.util.zip.ZipInputStream
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

trait DownloadedGazetteer extends GazetteerSource:
  def url: Plugin.Http.Url

  def read(text: DownloadedGazetteer.Text): Either[Problem, List[GazetteerPlace]]

  def fetch(http: Plugin.Http): Either[Problem, List[GazetteerPlace]] = download(http).flatMap(read)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def download(http: Plugin.Http): Either[Problem, DownloadedGazetteer.Text] =
    http.fetch(url) match
      case Left(e)                           => Left(e)
      case Right(r) if r.status.value != 200 =>
        Left(
          Problem.Upstream.Http.here(
            Problem.Upstream.Name(
              s"${scala.util.Try(java.net.URI.create(s"$url").getHost).toOption.flatMap(Option(_)).getOrElse(s"$url")}"
            ),
            Problem.Upstream.Url(s"$url"),
            r.status,
            External.ReplyExcerpt.head(new String(r.body.value.take(300), "UTF-8"))
          )
        )
      case Right(r) =>
        if url.value.endsWith(".zip") then DownloadedGazetteer.unzip(r.body)
        else Right(DownloadedGazetteer.Text(String(r.body.value, UTF_8)))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  protected def str(o: JsonObject, keys: String*): Option[DownloadedGazetteer.Text] =
    keys.iterator
      .flatMap(k => o(k).flatMap(_.asString).filter(_.nonEmpty))
      .nextOption()
      .map(DownloadedGazetteer.Text(_))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  protected def slugify(name: GazetteerName.Name): DownloadedGazetteer.Slug =
    DownloadedGazetteer.Slug(
      name.value.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_|_$", "")
    )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  protected def span(a: DownloadedGazetteer.Year, b: DownloadedGazetteer.Year): Option[Period] =
    Option
      .when(a.value.isValidInt && b.value.isValidInt)(())
      .flatMap(_ => Period.from(Year(a.value.min(b.value).toInt), Year(a.value.max(b.value).toInt)).toOption)

object DownloadedGazetteer:
  type Slug = Slug.T
  object Slug extends Newtype[String, Pure]
  type Text = Text.T
  object Text extends Newtype[String, Pure]
  type Year = Year.T
  object Year extends Newtype[Long, Pure]

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def unzip(data: Plugin.HttpResponse.Body): Either[Problem, Text] =
    try
      val zis = ZipInputStream(ByteArrayInputStream(data.value))
      @annotation.tailrec
      def usable(e: java.util.zip.ZipEntry): Option[java.util.zip.ZipEntry] =
        if e == null then None
        else if e.isDirectory || e.getName.startsWith("__MACOSX") then usable(zis.getNextEntry)
        else Some(e)
      usable(zis.getNextEntry) match
        case None    => Left(Problem.Invalid.Missing.here(Problem.Field("a usable file in the zip")))
        case Some(_) => Right(Text(String(zis.readAllBytes(), UTF_8)))
    catch
      case e: Exception =>
        Left(
          Problem.Io.Corrupt(
            Problem.Io.Format.Zip,
            Problem.Where("the download"),
            Problem.Io.Damage.Unreadable(External.Reported.of(e))
          )
        )
