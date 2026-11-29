package com.histmersion
package plugins.media
import com.histmersion.util.problem.Problem

import com.histmersion.plugin.*
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

abstract class MuseumCollection(
    conf: CollectionSettings,
    provider: MuseumCollection.Provider,
    key: MuseumCollection.Key
) extends MediaCollection:
  override def perPlace: MediaCollection.PerPlace = conf.perPlace.asCollectionPerPlace
  override def requestIntervalMs: MediaCollection.RequestIntervalMs = conf.requestIntervalMs
  override def refusalBackoffMs: List[MediaCollection.RefusalBackoffMs] =
    conf.refusalBackoffMs.map(ms => ms)
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  override def check: Either[Problem, Unit] =
    Either.cond(
      conf.enabled.value,
      (),
      Problem.Refused
        .Disabled(Problem.Refused.Feature(s"$provider"), Problem.SettingKey(s"histmersion.$key.enabled"), None, None)
    )

object MuseumCollection:
  type Provider = Provider.T
  object Provider extends Newtype[String, Pure]
  type Key = Key.T
  object Key extends Newtype[String, Pure]
