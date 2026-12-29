package com.histmersion
package config.plugins

import domain.kernel.problem.Problems
import kernel.boundary.config.NewtypeConfig.given
import plugin.api.{Files, Plugin, Processes, Settings}
import util.http.Url
import util.nonempty.NonEmptyVector
import util.plugins.{Grants, PluginSet}
import util.runtime.Plan

import hearth.kindlings.sconfigderivation.{ConfigReader, ConfigWriter}
import org.ekrich.config.{Config, ConfigException, ConfigFactory, ConfigResolveOptions, ConfigUtil, ConfigValueFactory}

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.HashMap

import scala.jdk.CollectionConverters.*

final class PluginsConfig private (root: Config, environment: Map[String, String], consent: PluginsConfig.Consent)
    extends PluginSet.Configuration:
  def approval(plugin: Plugin.Info, loader: ClassLoader): Either[Problems, Grants.Approval] =
    val id = ConfigWriter[Plugin.Info.Id].to(plugin.id).unwrapped.toString
    val unreadable = NonEmptyVector.one(PluginSet.Problem.UnreadableGrants(plugin.id))
    try
      PluginsConfig.manifest(loader, id).toRight(unreadable).flatMap { declared =>
        val reaches = PluginsConfig.reaching.exists(field => PluginsConfig.texts(declared, field).nonEmpty)
        if !reaches || consent == PluginsConfig.Consent.Given then Right(Grants.Approval.Approved)
        else
          val canonical = (PluginsConfig.reaching :+ "registries")
            .map(field => s"$field=${PluginsConfig.texts(declared, field).mkString(",")}")
            .mkString("\n")
          val path = ConfigUtil.joinPath("histmersion", "plugin-host", "approved-grants", id)
          val approved = if root.hasPath(path) then Some(root.getString(path).trim) else None
          val digest = PluginsConfig.sha256(canonical)
          if approved.contains(digest) then Right(Grants.Approval.Approved)
          else
            ConfigReader[Grants.Digest]
              .from(ConfigValueFactory.fromAnyRef(digest))
              .left
              .map(_ => unreadable)
              .map(Grants.Approval.Awaiting(_))
      }
    catch case _: ConfigException => Left(unreadable)

  private def passed: Set[String] =
    val path = ConfigUtil.joinPath("histmersion", "plugin-host", "secret-variables")
    if !root.hasPath(path) then Set.empty
    else ConfigReader[Vector[String]].from(root.getValue(path)).fold(_ => Set.empty, _.toSet)

  def order: Either[Problems, Vector[Plugin.Info.Id]] =
    val path = ConfigUtil.joinPath("histmersion", "plugins", "order")
    if !root.hasPath(path) then Right(Vector.empty)
    else
      ConfigReader[Vector[Plugin.Info.Id]]
        .from(root.getValue(path))
        .left
        .map(_ => NonEmptyVector.one(PluginSet.Problem.UnreadableOrder))

  def configured: Vector[Plugin.Info.Id] =
    val path = ConfigUtil.joinPath("histmersion", "plugins")
    try
      if !root.hasPath(path) then Vector.empty
      else
        root
          .getConfig(path)
          .root
          .keySet
          .asScala
          .toVector
          .filterNot(_ == "order")
          .sorted
          .flatMap(id => ConfigReader[Plugin.Info.Id].from(ConfigValueFactory.fromAnyRef(id)).toOption)
    catch case _: ConfigException => Vector.empty

  def block(plugin: Plugin.Info, loader: ClassLoader): Either[Problems, PluginBlock] =
    val id = ConfigWriter[Plugin.Info.Id].to(plugin.id).unwrapped.toString
    val unreadable = NonEmptyVector.one(PluginSet.Problem.UnreadableDefaults(plugin.id))
    try
      PluginsConfig.defaults(loader, id).toRight(unreadable).map { written =>
        val defaults = PluginsConfig.resolved(defaults = written, variables = variables)
        val path = ConfigUtil.joinPath("histmersion", "plugins", id)
        val user = if root.hasPath(path) then root.getConfig(path) else ConfigFactory.empty
        val host = FirstPartySettings.of(plugin.id).fold(ConfigFactory.empty)(_.fallback(root))
        PluginBlock(
          plugin.id,
          user.withFallback(host).withFallback(defaults),
          PluginsConfig.unknown(user = user, defaults = defaults),
          environment,
          passed
        )
      }
    catch case _: ConfigException => Left(unreadable)

  def grants(plugin: Plugin.Info, loader: ClassLoader): Either[Problems, Grants] =
    val id = ConfigWriter[Plugin.Info.Id].to(plugin.id).unwrapped.toString
    val unreadable = NonEmptyVector.one(PluginSet.Problem.UnreadableGrants(plugin.id))
    try
      val read =
        for
          declared <- PluginsConfig.manifest(loader, id)
          hosts <- PluginsConfig.listed[Url.Host](declared, "hosts")
          roots <- PluginsConfig.listed[Files.Root](declared, "roots")
          tools <- PluginsConfig.listed[Processes.Tool](declared, "tools")
          extensions <- PluginsConfig.listed[Grants.Extension](declared, "registries")
          endpoints <- PluginsConfig.listed[Settings.Key](declared, "endpoints")
          commands <- PluginsConfig.listed[Settings.Key](declared, "commands")
        yield Grants(hosts, roots, tools, extensions, endpoints = endpoints, commands = commands)
      read.toRight(unreadable)
    catch case _: ConfigException => Left(unreadable)

  private def variables: Config =
    val named = HashMap[String, Object]()
    environment.foreach((name, value) =>
      if PluginsConfig.variable.matches(name) then { val _ = named.put(name, value) }
    )
    ConfigFactory.parseMap(named)

object PluginsConfig:
  def of(root: Config, environment: Map[String, String]): PluginsConfig =
    PluginsConfig(root, environment, Consent.Asked)

  def approving(root: Config, environment: Map[String, String]): PluginsConfig =
    PluginsConfig(root, environment, Consent.Given)

  enum Consent derives CanEqual:
    case Asked, Given

  private def reaching: Vector[String] = Vector("hosts", "roots", "tools", "endpoints", "commands")

  private def texts(declared: Config, field: String): Vector[String] =
    if !declared.hasPath(field) then Vector.empty
    else ConfigReader[Vector[String]].from(declared.getValue(field)).fold(_ => Vector("?"), identity)

  private def sha256(text: String): String =
    MessageDigest
      .getInstance("SHA-256")
      .digest(text.getBytes(StandardCharsets.UTF_8))
      .map(byte => Integer.toHexString((byte & 0xff) | 256).substring(1))
      .mkString

  def keys: Vector[Plan.Key] =
    Vector(Plan.Key("histmersion.plugins"), Plan.Key("histmersion.plugin-host.approved-grants")) ++
      FirstPartySettings.keys

  def rebuild(changed: Set[Plan.Key]): PluginSet.Rebuild =
    val concerned = changed.toVector.map(key => plugin(key).toSet ++ FirstPartySettings.readers(key))
    if concerned.nonEmpty && concerned.forall(_.nonEmpty) then PluginSet.Rebuild.Only(concerned.flatten.toSet)
    else PluginSet.Rebuild.Everything

  private def plugin(key: Plan.Key): Option[Plugin.Info.Id] =
    val path = ConfigWriter[Plan.Key].to(key).unwrapped.toString
    try
      ConfigUtil.splitPath(path).asScala.toList match
        case "histmersion" :: "plugins" :: id :: _ if id != "order" =>
          ConfigReader[Plugin.Info.Id].from(ConfigValueFactory.fromAnyRef(id)).toOption
        case _ => None
    catch case _: ConfigException => None

  private def variable = "[A-Za-z_][A-Za-z0-9_]*".r

  private def resolved(defaults: Config, variables: Config): Config =
    val borrowed = variables.root.keySet.asScala.toVector.filterNot(name => defaults.root.containsKey(name))
    val whole = defaults.withFallback(variables).resolve(ConfigResolveOptions.noSystem)
    borrowed.foldLeft(whole)((kept, name) => kept.withoutPath(ConfigUtil.joinPath(name)))

  private def listed[A](declared: Config, key: String)(using reader: ConfigReader[Vector[A]]): Option[Vector[A]] =
    if !declared.hasPath(key) then Some(Vector.empty) else reader.from(declared.getValue(key)).toOption

  def declared(plugin: Plugin.Info.Id, loader: ClassLoader): Option[Config] =
    val id = ConfigWriter[Plugin.Info.Id].to(plugin).unwrapped.toString
    try defaults(loader, id).map(_.atPath(ConfigUtil.joinPath("histmersion", "plugins", id)))
    catch case _: ConfigException => None

  private def defaults(loader: ClassLoader, id: String): Option[Config] =
    resource(loader, s"META-INF/histmersion/plugins/$id.conf")

  private def manifest(loader: ClassLoader, id: String): Option[Config] =
    resource(loader, s"META-INF/histmersion/grants/$id.conf")

  private def resource(loader: ClassLoader, path: String): Option[Config] =
    if loader.getResources(path).asScala.size > 1 then None
    else
      Some(Option(loader.getResourceAsStream(path)).fold(ConfigFactory.empty) { stream =>
        try ConfigFactory.parseString(String(stream.readAllBytes(), "UTF-8"))
        finally stream.close()
      })

  private def unknown(user: Config, defaults: Config): Vector[String] =
    val keys: Vector[String] = user.entrySet.asScala.toVector.map(entry => String.valueOf(entry.getKey))
    keys.filter(key => key != "enabled" && !defaults.hasPathOrNull(key)).sorted
