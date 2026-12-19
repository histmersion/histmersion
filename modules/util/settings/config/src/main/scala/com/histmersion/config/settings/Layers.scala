package com.histmersion
package config.settings

import kernel.boundary.config.NewtypeConfig.given
import util.nonempty.NonEmptyVector
import util.settings.{Catalogue, Page, Setting}

import hearth.kindlings.sconfigderivation.{ConfigReader, ConfigWriter}
import org.ekrich.config.{
  Config,
  ConfigException,
  ConfigFactory,
  ConfigIncludeContext,
  ConfigIncluder,
  ConfigObject,
  ConfigOrigin,
  ConfigParseOptions,
  ConfigRenderOptions,
  ConfigResolveOptions,
  ConfigUtil,
  ConfigValue,
  ConfigValueFactory
}

import java.lang.{Boolean as Flag, Double as Real, Long as Whole}
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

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
    Layers.of(
      origin.reference,
      Layers.UserFile(path = origin.path, text = Some(text), included = origin.included),
      origin.variables
    )

  def reread(
      written: Option[Page.File.Text],
      included: Map[Setting.Lock.File, Page.File.Text]
  ): Either[Setting.Problem, Layers] =
    Layers.of(origin.reference, Layers.UserFile.of(origin.path, written, included), origin.variables)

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
      val written = Layers.written(user, path, origin.included.keySet)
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
          Setting.Reading(
            setting,
            inFile = inFile,
            effective = Layers.rendered(resolved, path),
            source,
            credential = None,
            lock = lock
          )
    }

object Layers:
  final case class UserFile(
      path: Option[String],
      text: Option[String],
      included: Map[Setting.Lock.File, String] = Map.empty
  )

  object UserFile:
    def none: UserFile = UserFile(path = None, text = None)

    final case class Located(directory: String, name: String) derives CanEqual:
      def path: String = s"$directory/$name"

    def located(environment: Map[String, String], home: String): Located =
      def set(variable: String): Option[String] = environment.get(variable).map(_.trim).filter(_.nonEmpty)
      val file = set("HISTMERSION_CONFIG")
        .map(path => if path == "~" || path.startsWith("~/") then home + path.drop(1) else path)
        .getOrElse(s"${set("XDG_CONFIG_HOME").getOrElse(s"$home/.config")}/histmersion/$userFileName")
      file.lastIndexOf('/') match
        case -1    => Located(directory = ".", name = file)
        case 0     => Located(directory = "/", name = file.drop(1))
        case slash => Located(directory = file.take(slash), name = file.drop(slash + 1))

    def of(
        path: Option[String],
        written: Option[Page.File.Text],
        included: Map[Setting.Lock.File, Page.File.Text]
    ): UserFile =
      UserFile(path = path, text = written.map(raw), included = included.map((file, text) => file -> raw(text)))

  final private case class Origin(
      reference: String,
      path: Option[String],
      variables: Map[String, String],
      included: Map[Setting.Lock.File, String]
  )

  def includes(text: Page.File.Text): Either[Setting.Problem, Vector[Setting.Lock.File]] =
    val asked = AtomicReference(Vector.empty[Setting.Lock.File])
    try
      Right(ConfigFactory.parseString(raw(text), parsing(userFileName, Includer(Map.empty, Vector.empty, asked))))
        .map(_ => asked.get.distinct)
    catch case refused: ConfigException => Left(unreadable(refused))

  final private class Includer(
      texts: Map[Setting.Lock.File, String],
      chain: Vector[Setting.Lock.File],
      asked: AtomicReference[Vector[Setting.Lock.File]]
  ) extends ConfigIncluder:
    def withFallback(fallback: ConfigIncluder): ConfigIncluder = this
    def include(context: ConfigIncludeContext, what: String): ConfigObject = included(what)

    private def included(name: String): ConfigObject =
      val file = ReferenceConf.read[Setting.Lock.File](name)
      asked.updateAndGet(_ :+ file)
      texts
        .get(file)
        .filterNot(_ => chain.contains(file))
        .fold(ConfigFactory.empty.root)(text =>
          ConfigFactory.parseString(text, parsing(name, Includer(texts, chain :+ file, asked))).root
        )

  private def userFileName = "histmersion.conf"

  private def parsing(description: String, includer: Includer): ConfigParseOptions =
    ConfigParseOptions.defaults.setOriginDescription(description).setIncluder(includer)

  private def raw(text: Page.File.Text): String = Layers.text(ConfigWriter[Page.File.Text].to(text))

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
      val includer = Includer(user.included, Vector.empty, AtomicReference(Vector.empty))
      val written =
        user.text.fold(ConfigFactory.empty)(text => ConfigFactory.parseString(text, parsing(userFileName, includer)))
      val catalogue = ReferenceConf.of(reference).catalogue
      val (outside, inside) =
        unknown(written.root, prefix = None, catalogue).partition(_.under(Layers.rootKey) == Setting.Placement.Outside)
      for
        _ <- NonEmptyVector.from(inside).map(Setting.Problem.Undeclared(_)).toLeft(())
        overrides <- overridden(catalogue, environment)
      yield
        val resolved = overrides.withFallback(written).withFallback(defaults).resolve(ConfigResolveOptions.noSystem)
        Layers(
          user = written,
          environment = overrides,
          resolved = resolved,
          file = described(user, outside),
          origin = Origin(reference, user.path, environment, user.included)
        )
    catch case refused: ConfigException => Left(unreadable(refused))

  private def rootKey: Setting.Key = Setting.Key("histmersion")

  private def described(user: UserFile, unknown: Vector[Setting.Key]): Page.File =
    Page.File(
      path = user.path.map(ReferenceConf.read[Page.File.Path]),
      presence = user.text.fold(Page.File.Presence.Missing)(_ => Page.File.Presence.Exists),
      version = user.text.fold(Page.File.Version.missing)(text => ReferenceConf.read[Page.File.Text](text).version),
      unknown = unknown.map(Page.File.Unknown.OutsideRoot(_))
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
      if text.trim.startsWith("[") then
        try Some(ConfigFactory.parseString(s"items = $text").getList("items"))
        catch case _: ConfigException => None
      else Some(ConfigValueFactory.fromIterable(text.split(',').toList.map(_.trim).filter(_.nonEmpty).asJava))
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

  private def written(
      user: Config,
      path: String,
      included: Set[Setting.Lock.File]
  ): Either[Setting.Lock, Option[Setting.Value]] =
    try
      Option
        .when(user.hasPath(path))(user.getValue(path).origin.description)
        .flatMap(description => included.find(file => from(description, file)))
        .map(Setting.Lock.Included(_))
        .toLeft(rendered(user, path))
    catch case _: ConfigException.NotResolved => Left(Setting.Lock.Substituted)

  private def from(description: String, file: Setting.Lock.File): Boolean =
    val name = text(ConfigWriter[Setting.Lock.File].to(file))
    description == name || description.startsWith(name + ":")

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
