package com.histmersion
package server

import api.kernel.BuildId
import api.settings.instance.About
import kernel.boundary.config.NewtypeConfig.given
import kernel.boundary.text.Show.shown
import util.storage.{Files, Key, Location}

import hearth.kindlings.sconfigderivation.ConfigReader
import org.ekrich.config.{ConfigException, ConfigFactory}

final case class Bundled(
    reference: String,
    index: String,
    built: Option[BuildId],
    commit: Option[About.Build.Commit],
    commitDate: Option[About.Build.Date],
    loader: ClassLoader
)

object Bundled:
  def text(loader: ClassLoader, key: Key): Either[String, String] =
    Files
      .resource(Location.Install, loader, key)
      .left
      .map(_.toString)
      .map(_.text)
      .filterOrElse(_.nonEmpty, s"empty bundled resource: ${key.shown}")

  def read(loader: ClassLoader): Bundled =
    val reference =
      text(loader, Key("reference.conf")).fold(reason => throw IllegalStateException(reason), identity)
    val index =
      text(loader, Key("web/index.html")).fold(reason => throw IllegalStateException(reason), identity)
    val built = Option(loader.getResourceAsStream(WebPage.buildResource)).flatMap { buildStream =>
      try BuildId.read(String(buildStream.readAllBytes(), "UTF-8").trim)
      finally buildStream.close()
    }
    val stamp = text(loader, Key("histmersion/build-stamp.properties"))
    Bundled(
      reference = reference,
      index = index,
      built = built,
      commit = stamp.toOption.flatMap(written => stamped[About.Build.Commit](properties = written, key = "commit")),
      commitDate = stamp.toOption.flatMap(written => stamped[About.Build.Date](properties = written, key = "date")),
      loader = loader
    )

  private[server] def stamped[A](properties: String, key: String)(using reader: ConfigReader[A]): Option[A] =
    try
      val read = ConfigFactory.parseString(properties)
      Option.when(read.hasPath(key))(read.getValue(key)).flatMap(value => reader.from(value).toOption)
    catch case _: ConfigException => None
