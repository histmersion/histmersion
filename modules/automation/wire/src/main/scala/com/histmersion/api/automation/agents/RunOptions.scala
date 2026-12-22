package com.histmersion
package api.automation.agents

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.Strict.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.encodedName

@encodedName("RunOptions")
final case class RunOptions(
    fix: Option[RunOptions.Switch],
    rounds: Option[RunInfo.Count],
    title: Option[RunInfo.Text],
    kind: Option[RunInfo.Text],
    query: Option[RunInfo.Text],
    topics: Option[Vector[RunInfo.Text]],
    tags: Option[Vector[RunInfo.Text]],
    modelFor: Option[Vector[RunOptions.Model]],
    notes: Option[Vector[RunInfo.Text]],
    chainReview: Option[RunOptions.Switch],
    minSources: Option[RunInfo.Count],
    maxArticles: Option[RunInfo.Count],
    autoIngest: Option[RunInfo.Count],
    hint: Option[RunOptions.Hint],
    subGoals: Option[RunInfo.Count],
    oaBacklog: Option[RunOptions.Switch]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object RunOptions:
  @encodedName("RunModelOverride")
  final case class Model(role: RunInfo.Role, model: RunInfo.Model) derives KindlingsJsonValueCodec, KindlingsSchema

  type Switch = Switch.T
  object Switch extends Newtype[Boolean, Pure]
  type Hint = Hint.T
  object Hint extends Newtype[Long, Pure]
