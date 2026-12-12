package com.histmersion
package plugins.gazetteers

import plugin.api.{
  GazetteerName,
  GazetteerPlace,
  GazetteerSource,
  Http,
  Json,
  Period,
  Plugin,
  Settings,
  Text,
  Year,
  Zip
}

import scala.language.experimental.captureChecking

trait DownloadedGazetteer extends GazetteerSource:
  def url: Http.Url
  def read(json: Json): Either[Plugin.Failure, Vector[GazetteerPlace]]

  def fetch(http: Http^): Either[Plugin.Failure, Vector[GazetteerPlace]] =
    http.get(url, Vector.empty).flatMap { answer =>
      val text =
        if url.plain.endsWith(".zip") then Zip.first(answer.body.plain).map(Text.utf8)
        else Right(Text.utf8(answer.body.plain))
      text.flatMap(Json.parse).flatMap(read)
    }

object DownloadedGazetteer:
  def features(json: Json): Either[Plugin.Failure, Vector[Json]] =
    json.asObject.flatMap(_("features")).flatMap(_.asArray).orElse(json.asArray).toRight(garbled)

  def text(fields: Json.Fields, keys: String*): Option[String] =
    keys.iterator.flatMap(key => fields(key).flatMap(_.asString).filter(_.nonEmpty)).nextOption()

  def slug(name: GazetteerName.Name): String =
    Text.lower(name.plain).replaceAll("[^a-z0-9]+", "_").stripPrefix("_").stripSuffix("_")

  def setting(settings: Settings, key: Settings.Key): Either[Plugin.Failure, String] =
    settings
      .text(key)
      .flatMap(_.map(_.plain).filter(_.nonEmpty).toRight(Plugin.Failure.Invalid(Plugin.Failure.Field.of(key.plain))))

  def period(first: Long, last: Long): Option[Period] =
    Option.when(first.isValidInt && last.isValidInt)(()).flatMap { _ =>
      Period.from(start = Year.of(first.min(last).toInt), end = Year.of(first.max(last).toInt)).toOption
    }

  def garbled: Plugin.Failure = Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled)
