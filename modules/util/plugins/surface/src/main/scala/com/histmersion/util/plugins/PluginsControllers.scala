package com.histmersion
package util.plugins

import api.plugins.PluginsReport
import domain.kernel.problem.Problems
import operations.registry.Answers
import plugin.api.{Plugin, Registry}
import util.runtime.Live

import io.scalaland.chimney.dsl.*

import scala.caps.SharedCapability

final class PluginsControllers(
    plugins: Live[PluginSet],
    answers: Answers,
    named: PluginsControllers.Named,
    record: RelinkRecord^
) extends SharedCapability:
  def list: Either[Problems, PluginsReport] =
    val set = plugins.current
    val (installed, unread) = record.linked() match
      case Right(linked)  => (linked.into[Option[PluginsReport.Installed]].transform, Vector.empty)
      case Left(problems) => (None, problems.toVector.map(answers.wire))
    def entries[A](
        contributions: Vector[Staged.Contribution[A]],
        plugin: Plugin.Info.Id,
        kind: PluginsReport.Kind
    ): Vector[PluginsReport.Provides] =
      contributions
        .filter(_.plugin == plugin)
        .map(c => PluginsReport.Provides.contribution(kind, PluginsReport.Id.lift.rewrapped(c.id)))
    named.modelProviders.map { providers =>
      PluginsReport(
        PluginsReport.SpiVersion.lift.rewrapped(Plugin.Spi.current),
        set.plugins.map { entry =>
          val (enabled, state, errors) = entry.status match
            case PluginSet.Status.Registered =>
              (PluginsReport.Enabled(literal = true), PluginsReport.State.Registered, Vector.empty)
            case PluginSet.Status.Disabled =>
              (PluginsReport.Enabled(literal = false), PluginsReport.State.Disabled, Vector.empty)
            case PluginSet.Status.Failed(problems) =>
              (PluginsReport.Enabled(literal = true), PluginsReport.State.Failed, problems.toVector.map(answers.wire))
          val provides = entries(set.vaults, entry.info.id, PluginsReport.Kind.Vault) ++
            entries(set.fetchers, entry.info.id, PluginsReport.Kind.Fetcher) ++
            entries(set.collections, entry.info.id, PluginsReport.Kind.Collection) ++
            entries(set.catalogues, entry.info.id, PluginsReport.Kind.Catalogue) ++
            entries(set.gazetteers, entry.info.id, PluginsReport.Kind.Gazetteer) ++
            entries(set.refiners, entry.info.id, PluginsReport.Kind.Refiner) ++
            entries(set.media, entry.info.id, PluginsReport.Kind.Media) ++
            entries(set.ai, entry.info.id, PluginsReport.Kind.Ai)
          PluginsReport.Entry(
            PluginsReport.Id.lift.rewrapped(entry.info.id),
            PluginsReport.Version.lift.rewrapped(entry.info.version),
            PluginsReport.SpiVersion.lift.rewrapped(entry.info.spi),
            enabled,
            state,
            provides,
            errors
          )
        },
        set.notes.map(answers.wire) ++ unread,
        PluginsControllers.notInstalled(set, fetchChain = named.fetchChain, modelProviders = providers),
        installed
      )
    }

object PluginsControllers:
  trait Named:
    def fetchChain: Vector[Registry.Id]
    def modelProviders: Either[Problems, Vector[Registry.Id]]

  def notInstalled(
      set: PluginSet,
      fetchChain: Vector[Registry.Id],
      modelProviders: Vector[Registry.Id]
  ): Vector[PluginsReport.Named] =
    val found = set.notes.collect {
      case PluginSet.Problem.NotInstalled(plugin) =>
        PluginsReport.Id.lift.rewrapped(plugin) -> PluginsReport.Where.Order
      case PluginSet.Problem.UnclaimedSettings(plugin) =>
        PluginsReport.Id.lift.rewrapped(plugin) -> PluginsReport.Where.Settings
    } ++ fetchChain
      .filterNot(id => set.fetchers.exists(_.id == id))
      .map(id => PluginsReport.Id.lift.rewrapped(id) -> PluginsReport.Where.FetchChain) ++ modelProviders
      .filterNot(id => set.ai.exists(_.id == id))
      .map(id => PluginsReport.Id.lift.rewrapped(id) -> PluginsReport.Where.ModelChain)
    found
      .map(_._1)
      .distinct
      .sorted
      .map(id => PluginsReport.Named(id, found.collect { case (named, where) if named == id => where }.distinct))
