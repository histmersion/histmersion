package com.histmersion.config.settings

import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import com.histmersion.util.settings.{Catalogue, Page, Setting}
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
import java.lang.{Boolean as Flag, Double as Real, Long as Whole}
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import scala.jdk.CollectionConverters.*

final class Layers private (
    user: Config,
    environment: Config,
    val resolved: Config,
    val file: Page.File
):
  def setup: Page.Setup =
    val completed = resolved.hasPath(Layers.completed) && resolved.getBoolean(Layers.completed)
    val setsAnything = user.hasPath(Layers.root) && !user.getConfig(Layers.root).isEmpty
    if completed || setsAnything then Page.Setup.Done else Page.Setup.Due

  def readings(catalogue: Catalogue): Vector[Setting.Reading] =
    catalogue.settings.map { setting =>
      val path = Layers.path(setting.key)
      val inFile = Layers.rendered(user, path)
      val source =
        if environment.hasPath(path) then Setting.Source.Environment
        else if inFile.isDefined then Setting.Source.File
        else Setting.Source.Default
      setting.credential match
        case Some(rule) =>
          val disclosure = Layers.text(resolved, path).fold(Setting.Disclosure.unset)(_.disclosed(rule))
          Setting.Reading(setting, inFile = None, effective = None, source = source, credential = Some(disclosure))
        case None =>
          Setting.Reading(setting, inFile, Layers.rendered(resolved, path), source, credential = None)
    }

object Layers:
  final case class UserFile(path: Option[String], text: Option[String])

  object UserFile:
    def none: UserFile = UserFile(path = None, text = None)

  private def root = "histmersion"
  private def completed = "histmersion.setup.completed"

  def of(
      reference: String,
      user: UserFile,
      environment: Map[String, String]
  ): Either[Setting.Problem, Layers] =
    try
      val defaults = ConfigFactory.parseString(reference)
      val written = user.text.fold(ConfigFactory.empty)(ConfigFactory.parseString)
      overridden(ReferenceConf.of(reference).catalogue, environment).map { overrides =>
        val resolved = overrides.withFallback(written).withFallback(defaults).resolve(ConfigResolveOptions.noSystem)
        Layers(user = written, environment = overrides, resolved = resolved, file = described(user))
      }
    catch case refused: ConfigException => Left(Setting.Problem.Unreadable(line(refused.origin)))

  private def described(user: UserFile): Page.File =
    Page.File(
      path = user.path.map(ReferenceConf.read[Page.File.Path]),
      presence = user.text.fold(Page.File.Presence.Missing)(_ => Page.File.Presence.Exists),
      version = user.text.fold(Page.File.Version.missing)(text => ReferenceConf.read[Page.File.Version](digest(text)))
    )

  private def digest(text: String): String =
    MessageDigest
      .getInstance("SHA-256")
      .digest(text.getBytes(StandardCharsets.UTF_8))
      .map(byte => String.format(Locale.ROOT, "%02x", Integer.valueOf(byte & 0xff)))
      .mkString

  private def overridden(catalogue: Catalogue, environment: Map[String, String]): Either[Setting.Problem, Config] =
    catalogue.settings.foldLeft[Either[Setting.Problem, Config]](Right(ConfigFactory.empty)) { (layer, setting) =>
      setting.variable.flatMap(variable => environment.get(name(variable)).map(variable -> _)) match
        case Some((variable, text)) =>
          for
            built <- layer
            typed <- value(setting.kind, text).toRight(Setting.Problem.Mistyped(variable, setting.kind))
          yield built.withValue(path(setting.key), typed)
        case None => layer
    }

  private def value(kind: Setting.Kind, text: String): Option[ConfigValue] = kind match
    case Setting.Kind.Items =>
      Some(ConfigValueFactory.fromIterable(text.split(',').toList.map(_.trim).filter(_.nonEmpty).asJava))
    case Setting.Kind.Number =>
      text.trim.toLongOption
        .map(whole => ConfigValueFactory.fromAnyRef(Whole.valueOf(whole)))
        .orElse(text.trim.toDoubleOption.map(real => ConfigValueFactory.fromAnyRef(Real.valueOf(real))))
    case Setting.Kind.Flag =>
      flag(text.trim.toLowerCase(Locale.ROOT)).map(set => ConfigValueFactory.fromAnyRef(set))
    case Setting.Kind.Text | Setting.Kind.Any => Some(ConfigValueFactory.fromAnyRef(text))

  private def flag(text: String): Option[Flag] = text match
    case "true" | "yes" | "on"  => Some(Flag.TRUE)
    case "false" | "no" | "off" => Some(Flag.FALSE)
    case _                      => None

  private def text(config: Config, path: String): Option[Setting.Text] =
    Option
      .when(config.hasPath(path))(config.getValue(path).unwrapped)
      .collect { case text: String => ReferenceConf.read[Setting.Text](text) }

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
