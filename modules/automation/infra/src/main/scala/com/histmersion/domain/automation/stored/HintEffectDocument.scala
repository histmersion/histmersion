package com.histmersion
package domain.automation.stored

import domain.automation.managers.Manager
import domain.automation.subjects.Goal
import domain.kernel.problem.Problems
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.Strict.given
import util.database.{DatabaseProblem, Schema}
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.scalaland.chimney.dsl.*

final private[automation] case class HintEffectDocument(
    action: Manager.Hint.Effect.Action,
    targets: Option[Vector[Manager.Hint.Effect.Target]],
    tag: Option[Manager.Hint.Effect.Tag],
    topic: Option[Manager.Hint.Effect.Topic],
    goal: Option[Goal.Slug],
    until: Option[Manager.Item.Hold.Until],
    untilSource: Option[Manager.Item.Hold.Source],
    priority: Option[Manager.Item.Priority],
    config: Option[ConfigDocument]
) derives KindlingsJsonValueCodec:
  def domain: Manager.Hint.Effect =
    this
      .into[Manager.Hint.Effect]
      .withFieldComputed(_.targets, _.targets.getOrElse(Vector.empty))
      .withFieldComputed(_.config, _.config.map(_.domain))
      .transform

private[automation] object HintEffectDocument:
  def of(effect: Manager.Hint.Effect): HintEffectDocument =
    effect
      .into[HintEffectDocument]
      .withFieldComputed(_.targets, written => Some(written.targets))
      .withFieldComputed(_.config, _.config.map(ConfigDocument.of))
      .transform

  def written(effect: Manager.Hint.Effect): String = writeToString(of(effect))

  def read(document: String): Either[Problems, Manager.Hint.Effect] =
    try Option(readFromString[HintEffectDocument](document)).map(_.domain).toRight(unreadable)
    catch case _: JsonReaderException => Left(unreadable)

  private def unreadable: Problems =
    NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("manager_hints"), Schema.Column("effect")))
