package com.histmersion
package config.plugins

import domain.kernel.problem.Problems
import kernel.Secret
import kernel.boundary.config.NewtypeConfig.given
import plugin.api.{Credential, Plugin, Registry, SecretVault, Settings}
import util.nonempty.NonEmptyVector
import util.plugins.PluginSet

import hearth.kindlings.sconfigderivation.{ConfigReader, ConfigWriter}
import org.ekrich.config.{Config, ConfigException, ConfigValueFactory, ConfigValueType}

import java.util.concurrent.atomic.AtomicReference

import scala.jdk.CollectionConverters.*

final class PluginBlock private[plugins] (
    plugin: Plugin.Info.Id,
    merged: Config,
    unknownKeys: Vector[String],
    environment: Map[String, String],
    listed: Set[String]
) extends PluginSet.Block,
      Settings:
  private val references = AtomicReference(Map.empty[String, String])

  def enabled: Either[Problems, Boolean] =
    lookup(Settings.Key("enabled"))(using ConfigReader[Boolean])
      .orElse(lookup(Settings.Key("enabled"))(using ConfigReader[String]).flatMap {
        case Some("true" | "yes" | "on")  => Right(Some(true))
        case Some("false" | "no" | "off") => Right(Some(false))
        case Some(_) | None               => Left(Plugin.Failure.Invalid(Plugin.Failure.Field("enabled")))
      })
      .left
      .map(_ => NonEmptyVector.one(PluginSet.Problem.Unreadable(plugin, Settings.Key("enabled"))))
      .map(_.getOrElse(false))

  def unknown: Vector[Settings.Key] = unknownKeys.map(PluginBlock.read[Settings.Key])

  def settings: Settings = this

  def asked: Either[Problems, Map[Credential.Setting, PluginSet.Reference]] =
    val parsed = references.get().toVector.sortBy(_._1).map((path, text) => path -> reference(path = path, text = text))
    NonEmptyVector.from(parsed.flatMap(_._2.left.toOption)) match
      case Some(problems) => Left(problems)
      case None           =>
        Right(parsed.collect { case (path, Right(found)) => PluginBlock.read[Credential.Setting](path) -> found }.toMap)

  def text(key: Settings.Key): Either[Plugin.Failure, Option[Settings.Text]] = lookup[Settings.Text](key)

  def texts(key: Settings.Key): Either[Plugin.Failure, Vector[Settings.Text]] =
    lookup[Vector[Settings.Text]](key).map(_.getOrElse(Vector.empty))

  def number(key: Settings.Key): Either[Plugin.Failure, Option[Settings.Number]] = lookup[Settings.Number](key)

  def flag(key: Settings.Key): Either[Plugin.Failure, Option[Settings.Flag]] = lookup[Settings.Flag](key)

  def credential(key: Settings.Key): Either[Plugin.Failure, Option[Credential]] =
    lookup[String](key).map(_.filter(_.trim.nonEmpty).map { text =>
      val _ = references.updateAndGet(_.updated(PluginBlock.path(key), text))
      Credential(Credential.Setting.lift.rewrapped(key))
    })

  def entries(key: Settings.Key): Either[Plugin.Failure, Vector[(Settings.Key, Option[Settings.Text])]] =
    val path = PluginBlock.path(key)
    val invalid = Plugin.Failure.Invalid(Plugin.Failure.Field.lift.rewrapped(key))
    try
      if !merged.hasPathOrNull(path) || merged.getIsNull(path) then Right(Vector.empty)
      else
        val block = merged.getObject(path)
        val names = block.keySet.asScala.toVector.sorted
        val read: Vector[Either[Plugin.Failure, (Settings.Key, Option[Settings.Text])]] = names.map { name =>
          val value = block.get(name)
          val entry = PluginBlock.read[Settings.Key](name)
          value.valueType match
            case ConfigValueType.NULL => Right(entry -> None)
            case ConfigValueType.STRING | ConfigValueType.NUMBER | ConfigValueType.BOOLEAN | ConfigValueType.LIST |
                ConfigValueType.OBJECT =>
              ConfigReader[Settings.Text].from(value).map(text => entry -> Some(text)).left.map(_ => invalid)
        }
        read.collectFirst { case Left(failure) => failure }.toLeft(read.collect { case Right(found) => found })
    catch case _: ConfigException => Left(invalid)

  private def lookup[A](key: Settings.Key)(using reader: ConfigReader[A]): Either[Plugin.Failure, Option[A]] =
    val path = PluginBlock.path(key)
    val invalid = Plugin.Failure.Invalid(Plugin.Failure.Field.lift.rewrapped(key))
    try
      if !merged.hasPath(path) then Right(None)
      else reader.from(merged.getValue(path)).map(Some(_)).left.map(_ => invalid)
    catch case _: ConfigException => Left(invalid)

  private def reference(path: String, text: String): Either[PluginSet.Problem, PluginSet.Reference] =
    val key = PluginBlock.read[Settings.Key](path)
    if FirstPartySettings.of(plugin).exists(_.literal(path)) then
      Right(PluginSet.Reference.Revealed(Secret(PluginBlock.read[SecretVault.Revealed](text))))
    else
      text.split(":", 2) match
        case Array("env", name) if !PluginBlock.passable(name, listed) =>
          Left(PluginSet.Problem.Unpassable(plugin, key, PluginBlock.read[PluginSet.Variable](name)))
        case Array("env", name) =>
          environment
            .get(name)
            .map(value => PluginSet.Reference.Revealed(Secret(PluginBlock.read[SecretVault.Revealed](value))))
            .toRight(PluginSet.Problem.Unset(plugin, key, PluginBlock.read[PluginSet.Variable](name)))
        case Array("value", literal) =>
          Right(PluginSet.Reference.Revealed(Secret(PluginBlock.read[SecretVault.Revealed](literal))))
        case Array(vault, inVault) if vault.nonEmpty =>
          Right(
            PluginSet.Reference.Vault(
              PluginBlock.read[Registry.Id](vault),
              PluginBlock.read[SecretVault.Reference](inVault)
            )
          )
        case _ => Left(PluginSet.Problem.NoReference(plugin, key))

object PluginBlock:
  private def path(key: Settings.Key): String = ConfigWriter[Settings.Key].to(key).unwrapped.toString

  def prefix: String = "HISTMERSION_PLUGIN_SECRET_"

  private def passable(name: String, listed: Set[String]): Boolean =
    (name.startsWith(prefix) && name.length > prefix.length) || listed.contains(name)

  private def read[T](text: String)(using reader: ConfigReader[T]): T =
    reader
      .from(ConfigValueFactory.fromAnyRef(text))
      .fold(refused => throw IllegalStateException(s"plugin settings: ${refused.toString}"), identity)
