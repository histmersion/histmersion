package com.histmersion
package plugins.media
import com.histmersion.util.problem.{Problem, Problems}

import com.histmersion.plugin.MediaCollection
import com.histmersion.plugin.Plugin
import com.histmersion.plugin.Plugin.Config.given
import com.histmersion.plugin.Secret
import hearth.kindlings.sconfigderivation.ConfigReader
import com.histmersion.plugin.Registry
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
abstract class KeyedPlugin(id: KeyedPlugin.Id, name: KeyedPlugin.Name) extends MediaPlugin(id.value):
  type Config = KeyedPlugin.Config

  protected def collection(
      c: KeyedPlugin.Config,
      key: Option[KeyedCollection.Key],
      ctx: Plugin.Context
  ): MediaCollection

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def register(c: KeyedPlugin.Config, ctx: Plugin.Context): Either[Problems, Unit] =
    c.apiKey
      .fold[Either[Problems, Option[KeyedCollection.Key]]](Right(None))(s =>
        ctx
          .secret(s)
          .map(v => Option(v).map(_.value.trim).filter(_.nonEmpty).map(KeyedCollection.Key(_)))
      )
      .flatMap(key =>
        ctx.mediaCollections
          .add(Registry.AddId(name.value), collection(c, key, ctx))
      )

object KeyedPlugin:
  type Id = Id.T
  object Id extends Newtype[String, Pure]
  type Name = Name.T
  object Name extends Newtype[String, Pure]

  final case class Config(apiKey: Option[Secret], media: MediaSettings) derives ConfigReader
