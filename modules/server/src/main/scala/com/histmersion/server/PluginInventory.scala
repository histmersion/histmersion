package com.histmersion
package server

import domain.kernel.problem.{Problem, Problems}
import kernel.boundary.text.Show.shown
import plugin.api.Plugin
import util.plugins.{Grants, PluginSet, Staged}
import util.plugins.guard.Guarded

import scala.util.Try

object PluginInventory:
  enum State derives CanEqual:
    case Registered, Disabled, Failed, Refused

    def word: String = this match
      case Registered => "registered"
      case Disabled   => "disabled"
      case Failed     => "failed"
      case Refused    => "refused"

  def rows(
      discovered: Guarded.Discovered,
      set: PluginSet,
      grants: Plugin.Info => Either[Problems, Grants]
  ): Vector[String] =
    val external = discovered.found.filter(_.ownership == Staged.Ownership.External).map(_.info).distinct
    val bundled = discovered.found.count(_.ownership == Staged.Ownership.Host)
    external.flatMap { info =>
      val status = set.status(info.id)
      val (state, detail) = judged(status)
      val head = row(Vector("plugin", info.id.plain, info.version.plain, info.spi.plain.toString, state.word, detail))
      val granted = grants(info).toOption.toVector.flatMap(granting(info.id, _))
      val jars = discovered.found
        .filter(_.info == info)
        .flatMap(found => jar(found).toVector)
        .distinct
        .map(name => row(Vector("jar", info.id.plain, name)))
      head +: (jars ++ granted ++ awaiting(info.id, status) ++ provided(set, info.id))
    } ++ Vector(row(Vector("bundled", bundled.toString)), row(Vector("spi", Plugin.Spi.current.plain.toString)))

  def judged(status: Option[PluginSet.Status]): (State, String) = status match
    case Some(PluginSet.Status.Registered)       => (State.Registered, "")
    case Some(PluginSet.Status.Disabled)         => (State.Disabled, "")
    case Some(PluginSet.Status.Failed(problems)) =>
      val listed = problems.toVector
      val state = if listed.exists(refusing) then State.Refused else State.Failed
      (state, listed.map(described).mkString("; "))
    case None => (State.Failed, "not admitted")

  def granting(plugin: Plugin.Info.Id, grants: Grants): Vector[String] =
    Vector(
      "hosts" -> grants.hosts.map(_.toString),
      "endpoints" -> grants.endpoints.map(_.plain),
      "roots" -> grants.roots.map(_.plain),
      "tools" -> grants.tools.map(_.plain),
      "commands" -> grants.commands.map(_.plain),
      "registries" -> grants.extensions.map(_.toString)
    ).collect {
      case (kind, values) if values.nonEmpty =>
        row(Vector("grant", plugin.plain, kind, values.mkString(",")))
    }

  def awaiting(plugin: Plugin.Info.Id, status: Option[PluginSet.Status]): Vector[String] = status match
    case Some(PluginSet.Status.Failed(problems)) =>
      problems.toVector.collect { case PluginSet.Problem.Unapproved(`plugin`, digest) =>
        row(Vector("approval", plugin.plain, digest.shown))
      }
    case Some(PluginSet.Status.Registered) | Some(PluginSet.Status.Disabled) | None => Vector.empty

  def provided(set: PluginSet, plugin: Plugin.Info.Id): Vector[String] =
    def of[A](kind: String, contributions: Vector[Staged.Contribution[A]]): Vector[String] =
      contributions.filter(_.plugin == plugin).map(c => row(Vector("provides", plugin.plain, kind, c.id.plain)))
    of("secret-vault", set.vaults) ++ of("source-fetcher", set.fetchers) ++
      of("source-collection", set.collections) ++ of("event-catalogue", set.catalogues) ++
      of("gazetteer-source", set.gazetteers) ++ of("site-type-refiner", set.refiners) ++
      of("media-collection", set.media) ++ of("ai-provider", set.ai)

  def text(rows: Vector[String]): String = rows.mkString("", "\n", "\n")

  def jar(found: Guarded.Found): Option[String] =
    for
      domain <- Option(found.plugin.getClass.getProtectionDomain)
      source <- Option(domain.getCodeSource)
      location <- Option(source.getLocation)
      path <- Try(location.toURI.getPath).toOption.flatMap(Option(_))
      name = path.substring(path.lastIndexOf('/') + 1)
      if name.endsWith(".jar")
    yield name

  private def refusing(problem: Problem): Boolean = problem match
    case PluginSet.Problem.Duplicate(_) | PluginSet.Problem.OtherSpi(_, _, _) | PluginSet.Problem.Misnamed(_) |
        PluginSet.Problem.Reserved(_) =>
      true
    case _ => false

  private def described(problem: Problem): String = flattened(problem.toString)

  private def flattened(text: String): String = text.map(c => if c == '\t' || c == '\n' then ' ' else c)

  private def row(fields: Vector[String]): String = fields.map(flattened).mkString("\t")
