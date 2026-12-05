package com.histmersion.config.settings

import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import com.histmersion.util.settings.{Catalogue, Page, Setting}
import hearth.kindlings.sconfigderivation.{ConfigReader, ConfigWriter}
import org.ekrich.config.{
  Config,
  ConfigException,
  ConfigFactory,
  ConfigObject,
  ConfigOrigin,
  ConfigRenderOptions,
  ConfigResolveOptions,
  ConfigUtil,
  ConfigValue,
  ConfigValueFactory
}
import java.lang.{Boolean as Flag, Double as Real, Long as Whole}
import java.util.Locale
import scala.annotation.tailrec
import scala.jdk.CollectionConverters.*

final class Layers private (
    private[settings] val user: Config,
    environment: Config,
    val resolved: Config,
    val file: Page.File,
    origin: Layers.Origin
):
  def withUserText(text: String): Either[Setting.Problem, Layers] =
    Layers.of(origin.reference, Layers.UserFile(path = origin.path, text = Some(text)), origin.variables)

  def reread(written: Option[Page.File.Text]): Either[Setting.Problem, Layers] =
    Layers.of(
      origin.reference,
      Layers
        .UserFile(path = origin.path, text = written.map(text => Layers.text(ConfigWriter[Page.File.Text].to(text)))),
      origin.variables
    )

  def keeping(running: Layers, keys: Vector[Setting.Key]): Layers =
    @tailrec def kept(paths: List[String], config: Config): Config = paths match
      case Nil                                            => config
      case path :: rest if running.resolved.hasPath(path) =>
        kept(rest, config.withValue(path, running.resolved.getValue(path)))
      case path :: rest => kept(rest, config.withoutPath(path))
    new Layers(user, environment, kept(keys.map(Layers.path).toList, resolved), file, origin)

  def changed(after: Layers): Vector[Setting.Key] =
    (Layers.leaves(resolved, Layers.root) ++ Layers.leaves(after.resolved, Layers.root)).distinct.sorted
      .filter(path => Layers.rendered(resolved, path) != Layers.rendered(after.resolved, path))
      .map(ReferenceConf.read[Setting.Key])

  def shadowing(key: Setting.Key, catalogue: Catalogue): Option[Setting.Variable] =
    catalogue.find(key).flatMap(_.variable).filter(_ => environment.hasPath(Layers.path(key)))

  def setup: Page.Setup =
    val completed = resolved.hasPath(Layers.completed) && resolved.getBoolean(Layers.completed)
    val setsAnything = user.hasPath(Layers.root) && !user.getConfig(Layers.root).isEmpty
    if completed || setsAnything then Page.Setup.Done else Page.Setup.Due

  def opened(catalogue: Catalogue): Vector[Setting] =
    Catalogue.openBlocks
      .flatMap(block => Layers.leaves(user, Layers.path(block)))
      .distinct
      .map(ReferenceConf.read[Setting.Key])
      .filter(key => catalogue.find(key).isEmpty)
      .flatMap(Catalogue.opened)

  def readings(catalogue: Catalogue): Vector[Setting.Reading] =
    (catalogue.settings ++ opened(catalogue)).map { setting =>
      val path = Layers.path(setting.key)
      val written = Layers.written(user, path)
      val inFile = written.toOption.flatten
      val lock = written.left.toOption
      val source =
        if environment.hasPath(path) then Setting.Source.Environment
        else if inFile.isDefined || lock.isDefined then Setting.Source.File
        else Setting.Source.Default
      setting.credential match
        case Some(rule) =>
          val disclosure = Layers.text(resolved, path).fold(Setting.Disclosure.unset)(_.disclosed(rule))
          Setting.Reading(
            setting,
            inFile = None,
            effective = None,
            source = source,
            credential = Some(disclosure),
            lock = lock
          )
        case None =>
          Setting.Reading(setting, inFile, Layers.rendered(resolved, path), source, credential = None, lock = lock)
    }

object Layers:
  final case class UserFile(path: Option[String], text: Option[String])

  object UserFile:
    def none: UserFile = UserFile(path = None, text = None)

  final private case class Origin(reference: String, path: Option[String], variables: Map[String, String])

  private def leaves(config: Config, path: String): Vector[String] =
    val found =
      try Option.when(config.hasPath(path))(config.getValue(path))
      catch case _: ConfigException => None
    found match
      case Some(block: ConfigObject) =>
        block.keySet.asScala.toVector.sorted.flatMap(name => leaves(config, path + "." + ConfigUtil.joinPath(name)))
      case Some(_) => Vector(path)
      case None    => Vector.empty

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
      val catalogue = ReferenceConf.of(reference).catalogue
      overridden(catalogue, environment).map { overrides =>
        val resolved = overrides.withFallback(written).withFallback(defaults).resolve(ConfigResolveOptions.noSystem)
        Layers(
          user = written,
          environment = overrides,
          resolved = resolved,
          file = described(user, unknown(written.root, prefix = None, catalogue)),
          origin = Origin(reference, user.path, environment)
        )
      }
    catch case refused: ConfigException => Left(unreadable(refused))

  private def described(user: UserFile, unknown: Vector[Setting.Key]): Page.File =
    Page.File(
      path = user.path.map(ReferenceConf.read[Page.File.Path]),
      presence = user.text.fold(Page.File.Presence.Missing)(_ => Page.File.Presence.Exists),
      version = user.text.fold(Page.File.Version.missing)(text => ReferenceConf.read[Page.File.Text](text).version),
      unknown = unknown.map(Page.File.Unknown.of)
    )

  private def unknown(block: ConfigObject, prefix: Option[String], catalogue: Catalogue): Vector[Setting.Key] =
    block.keySet.asScala.toVector.sorted.flatMap { name =>
      val path = prefix.fold(ConfigUtil.joinPath(name))(outer => outer + "." + ConfigUtil.joinPath(name))
      val key = ReferenceConf.read[Setting.Key](path)
      block.get(name) match
        case _ if declared(key, catalogue)           => Vector.empty
        case nested: ConfigObject if !nested.isEmpty => unknown(nested, Some(path), catalogue)
        case _ if leadsToSettings(key, catalogue)    => Vector.empty
        case _                                       => Vector(key)
    }

  private def declared(key: Setting.Key, catalogue: Catalogue): Boolean =
    catalogue.setting(key).isDefined || Catalogue.openBlocks.exists(open => key.under(open) == Setting.Placement.Inside)

  private def leadsToSettings(key: Setting.Key, catalogue: Catalogue): Boolean =
    (catalogue.settings.map(_.key) ++ Catalogue.openBlocks).exists(_.under(key) == Setting.Placement.Inside)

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

  private[settings] def value(kind: Setting.Kind, text: String): Option[ConfigValue] = kind match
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

  private def written(user: Config, path: String): Either[Setting.Lock, Option[Setting.Value]] =
    try Right(rendered(user, path))
    catch case _: ConfigException.NotResolved => Left(Setting.Lock.Substituted)

  private[settings] def rendered(config: Config, path: String): Option[Setting.Value] =
    Option
      .when(config.hasPath(path))(config.getValue(path).render(ConfigRenderOptions.concise))
      .map(ReferenceConf.read[Setting.Value])

  private def line(origin: ConfigOrigin | Null): Option[Setting.Line] =
    Option(origin)
      .map(_.lineNumber)
      .filter(_ > 0)
      .flatMap(found => ConfigReader[Setting.Line].from(ConfigValueFactory.fromAnyRef(Integer.valueOf(found))).toOption)

  private[settings] def path(key: Setting.Key): String = text(ConfigWriter[Setting.Key].to(key))

  private[settings] def unreadable(refused: ConfigException): Setting.Problem =
    Setting.Problem.Unreadable(line(refused.origin))

  private def name(variable: Setting.Variable): String = text(ConfigWriter[Setting.Variable].to(variable))

  private def text(written: ConfigValue): String = written.unwrapped.toString
