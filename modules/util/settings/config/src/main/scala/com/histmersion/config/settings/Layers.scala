package com.histmersion.config.settings

import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import com.histmersion.util.settings.{Catalogue, Setting}
import hearth.kindlings.sconfigderivation.{ConfigReader, ConfigWriter}
import org.ekrich.config.{
  Config,
  ConfigException,
  ConfigFactory,
  ConfigOrigin,
  ConfigRenderOptions,
  ConfigResolveOptions,
  ConfigValue,
  ConfigValueFactory
}
import scala.jdk.CollectionConverters.*

final class Layers private (user: Config, environment: Config, val resolved: Config):
  def readings(catalogue: Catalogue): Vector[Setting.Reading] =
    catalogue.settings.map { setting =>
      val path = Layers.path(setting.key)
      val inFile = Layers.rendered(user, path)
      val source =
        if environment.hasPath(path) then Setting.Source.Environment
        else if inFile.isDefined then Setting.Source.File
        else Setting.Source.Default
      Setting.Reading(setting, inFile, Layers.rendered(resolved, path), source)
    }

object Layers:
  def of(
      reference: String,
      user: Option[String],
      environment: Map[String, String]
  ): Either[Setting.Problem, Layers] =
    try
      val defaults = ConfigFactory.parseString(reference)
      val written = user.fold(ConfigFactory.empty)(ConfigFactory.parseString)
      val overrides = overridden(ReferenceConf.of(reference).catalogue, environment)
      val resolved = overrides.withFallback(written).withFallback(defaults).resolve(ConfigResolveOptions.noSystem)
      Right(Layers(user = written, environment = overrides, resolved = resolved))
    catch case refused: ConfigException => Left(Setting.Problem.Unreadable(line(refused.origin)))

  private def overridden(catalogue: Catalogue, environment: Map[String, String]): Config =
    catalogue.settings.foldLeft(ConfigFactory.empty) { (layer, setting) =>
      setting.variable.map(name).flatMap(environment.get) match
        case Some(text) => layer.withValue(path(setting.key), value(setting.kind, text))
        case None       => layer
    }

  private def value(kind: Setting.Kind, text: String): ConfigValue = kind match
    case Setting.Kind.Items =>
      ConfigValueFactory.fromIterable(text.split(',').toList.map(_.trim).filter(_.nonEmpty).asJava)
    case Setting.Kind.Text | Setting.Kind.Number | Setting.Kind.Flag | Setting.Kind.Any =>
      ConfigValueFactory.fromAnyRef(text)

  private def rendered(config: Config, path: String): Option[Setting.Value] =
    Option
      .when(config.hasPath(path))(config.getValue(path).render(ConfigRenderOptions.concise))
      .map(ReferenceConf.read[Setting.Value])

  private def line(origin: ConfigOrigin | Null): Option[Setting.Line] =
    Option(origin)
      .map(_.lineNumber)
      .filter(_ > 0)
      .flatMap(found => ConfigReader[Setting.Line].from(ConfigValueFactory.fromAnyRef(Integer.valueOf(found))).toOption)

  private def path(key: Setting.Key): String = text(ConfigWriter[Setting.Key].to(key))

  private def name(variable: Setting.Variable): String = text(ConfigWriter[Setting.Variable].to(variable))

  private def text(written: ConfigValue): String = written.unwrapped.toString
