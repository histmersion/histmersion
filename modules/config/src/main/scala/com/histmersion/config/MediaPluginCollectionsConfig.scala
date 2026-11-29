package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.Media)
final case class MediaPluginCollectionsConfig(
    licences: MediaPluginCollectionsConfig.Licences,
    perCollection: Map[MediaPluginCollectionsConfig.PerCollectionKey, MediaPluginCollectionsConfig.Licences]
) derives ConfigReader:
  def licencesFor(collection: MediaPluginCollectionsConfig.PerCollectionKey): MediaPluginCollectionsConfig.Licences =
    perCollection.getOrElse(collection, licences)

object MediaPluginCollectionsConfig:

  type Licences = Licences.T
  object Licences extends Newtype[String, Pure]
  type PerCollectionKey = PerCollectionKey.T
  object PerCollectionKey extends Newtype[String, Pure]:
    @tolerated(LintRule.Derives, "pending G18 (derives instead of hand-written givens)")
    @tolerated(LintRule.SilentPure, "pending G44 (a Pure newtype's option/either never fails)")
    given ConfigReader[Map[PerCollectionKey, Licences]] =
      ConfigReader.derived[Map[String, Licences]].emap { byName =>
        byName.foldLeft[Either[String, Map[PerCollectionKey, Licences]]](Right(Map.empty)) { case (acc, (name, v)) =>
          for
            done <- acc
            k <- PerCollectionKey.either(name)
          yield done.updated(k, v)
        }
      }
