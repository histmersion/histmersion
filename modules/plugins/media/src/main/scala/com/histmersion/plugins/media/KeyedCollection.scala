package com.histmersion
package plugins.media
import com.histmersion.util.problem.{External, Problem}

import com.histmersion.plugin.*
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

abstract class KeyedCollection(
    conf: CollectionSettings,
    plugin: KeyedCollection.Plugin,
    key: Option[KeyedCollection.Key],
    needs: KeyedCollection.Needs,
    settings: KeyedCollection.Settings
) extends MediaCollection:
  override def perPlace: MediaCollection.PerPlace = conf.perPlace.asCollectionPerPlace
  override def requestIntervalMs: MediaCollection.RequestIntervalMs = conf.requestIntervalMs
  override def refusalBackoffMs: List[MediaCollection.RefusalBackoffMs] =
    conf.refusalBackoffMs.map(ms => ms)
  override def latestYear: Option[Year] = conf.latestYear.map(y => y.asYear)
  val role = MediaCollection.Object

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  protected def described(text: String): MediaCollection.Description =
    MediaCollection.Description(text + (if key.isEmpty then " — NO KEY SET: not asked" else ""))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  override def check: Either[Problem, Unit] =
    if !conf.enabled.value then
      Left(
        Problem.Refused
          .Disabled(
            Problem.Refused.Feature(s"$title"),
            Problem.SettingKey(s"histmersion.$settings.enabled"),
            None,
            None
          )
      )
    else
      key
        .toRight(
          Problem.Config.Setting(
            Problem.SettingKey(s"histmersion.plugins.$plugin.api-key"),
            Problem.Config.Fault.KeyNeeded(External.PluginSaid.of(s"$needs"))
          )
        )
        .map(_ => ())

  protected def apiKey: KeyedCollection.Key = key.getOrElse(KeyedCollection.Key(""))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  protected def explain(e: Problem): Problem = e.answered.filter(_.refusesAccess) match
    case Some(status) =>
      Problem.Config.Setting(
        Problem.SettingKey(s"histmersion.plugins.${plugin.value}.api-key"),
        Problem.Config.Fault.Rejected(Problem.Upstream.Name(s"${plugin.value}"), status)
      )
    case None => e

object KeyedCollection:
  type Plugin = Plugin.T
  object Plugin extends Newtype[String, Pure]
  type Key = Key.T
  object Key extends Newtype[String, Pure]
  type Needs = Needs.T
  object Needs extends Newtype[String, Pure]
  type Settings = Settings.T
  object Settings extends Newtype[String, Pure]
