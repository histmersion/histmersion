package com.histmersion
package domain.automation.stored

import domain.automation.agents.AgentRole
import domain.automation.managers.Manager
import domain.automation.models.ModelRef
import domain.automation.subjects.Goal
import domain.kernel.problem.Problems
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.Strict.given
import util.database.{DatabaseProblem, Schema}
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.scalaland.chimney.dsl.*

final private[automation] case class ConfigDocument(
    maxRuns: Option[Manager.Config.Count],
    maxOpen: Option[Manager.Config.Count],
    rounds: Option[Manager.Config.Count],
    maxRunsPerArticle: Option[Manager.Config.Count],
    noProgressRuns: Option[Manager.Config.Count],
    reopenLimit: Option[Manager.Config.Count],
    cooldownMinutes: Option[Manager.Config.Minutes],
    lowWater: Option[Manager.Config.Count],
    refillBatch: Option[Manager.Config.Count],
    maxFailures: Option[Manager.Config.Count],
    budgetUsd: Option[Manager.Config.Usd],
    includeTags: Option[Vector[Manager.Config.Tag]],
    includeGoal: Option[Goal.Slug],
    models: Option[Vector[ConfigDocument.Override]],
    staleAfterDays: Option[Manager.Config.Days],
    inferFilter: Option[Manager.Config.Flag],
    minSources: Option[Manager.Config.Count],
    maxArticles: Option[Manager.Config.Count],
    sweeps: Option[Vector[Manager.Config.Sweep]],
    autoIngest: Option[Manager.Config.Flag],
    autoIngestPerDay: Option[Manager.Config.Count],
    dailyUsd: Option[Manager.Config.Usd],
    autoApprove: Option[Manager.Config.Flag],
    extendMinNew: Option[Manager.Config.Count]
) derives KindlingsJsonValueCodec:
  def domain: Manager.Config = this.transformInto[Manager.Config]

private[automation] object ConfigDocument:
  final case class Override(role: AgentRole.Name, model: ModelRef.Wire) derives KindlingsJsonValueCodec

  def of(config: Manager.Config): ConfigDocument = config.transformInto[ConfigDocument]

  def written(config: Manager.Config): String = writeToString(of(config))

  def read(document: String, table: Schema.Table, column: Schema.Column): Either[Problems, Manager.Config] =
    try Option(readFromString[ConfigDocument](document)).map(_.domain).toRight(unreadable(table, column))
    catch case _: JsonReaderException => Left(unreadable(table, column))

  private def unreadable(table: Schema.Table, column: Schema.Column): Problems =
    NonEmptyVector.one(DatabaseProblem.Unreadable(table, column))
