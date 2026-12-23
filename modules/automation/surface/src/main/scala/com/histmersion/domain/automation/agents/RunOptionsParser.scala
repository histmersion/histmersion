package com.histmersion
package domain.automation.agents

import api.automation.agents.{RunInfo, RunOptions as WireOptions}
import domain.automation.models.Chain
import domain.kernel.problem.Problems
import kernel.Newtype
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

object RunOptionsParser extends RunOptions.Reader, RunOptions.Writer:
  def written(options: RunOptions): RunJobs.Document =
    def switch(value: RunOptions.Switch): WireOptions.Switch = value match
      case RunOptions.Switch.On  => WireOptions.Switch(literal = true)
      case RunOptions.Switch.Off => WireOptions.Switch(literal = false)
    def listed(values: Vector[RunOptions.Text]): Option[Vector[RunInfo.Text]] =
      Option.when(values.nonEmpty)(values.map(RunInfo.Text.lift.carried(_)))
    val wire = WireOptions(
      fix = options.fix.map(switch),
      rounds = options.rounds.map(RunInfo.Count.lift.carried(_)),
      title = options.title.map(RunInfo.Text.lift.carried(_)),
      kind = options.kind.map(RunInfo.Text.lift.carried(_)),
      query = options.query.map(RunInfo.Text.lift.carried(_)),
      topics = options.topics.map(_.map(RunInfo.Text.lift.carried(_))),
      tags = options.tags.map(_.map(RunInfo.Text.lift.carried(_))),
      modelFor = Option.when(options.modelFor.nonEmpty)(
        options.modelFor.map(chosen =>
          WireOptions.Model(
            RunInfo.Role.lift.carried(chosen.role.name),
            RunInfo.Model.lift.carried(Chain.Spec.written(chosen.model))
          )
        )
      ),
      notes = listed(options.notes),
      chainReview = options.chainReview.map(switch),
      minSources = options.minSources.map(RunInfo.Count.lift.carried(_)),
      maxArticles = options.maxArticles.map(RunInfo.Count.lift.carried(_)),
      autoIngest = options.autoIngest.map(RunInfo.Count.lift.carried(_)),
      hint = options.hint.map(WireOptions.Hint.lift.carried(_)),
      subGoals = options.subGoals.map(RunInfo.Count.lift.carried(_)),
      oaBacklog = options.oaBacklog.map(switch)
    )
    RunJobs.Document.lift.carried(Text.of(writeToString(wire)))

  def read(document: RunJobs.Document): Either[Problems, RunOptions] =
    decoded(document).flatMap { value =>
      value.modelFor.toVector.flatten
        .foldLeft[Either[Problems, Vector[RunOptions.Model]]](Right(Vector.empty)) { (before, overrideModel) =>
          for
            found <- before
            role <- AgentRole
              .named(Text.role(overrideModel.role))
              .toRight(
                NonEmptyVector.one(RunOptions.Refused.UnknownRole(RunOptions.Text.lift.carried(overrideModel.role)))
              )
            model <- Chain.Spec.chain(Chain.Spec.lift.carried(overrideModel.model))
            _ <- Either.cond(model.models.nonEmpty, (), NonEmptyVector.one(RunOptions.Refused.Unreadable))
          yield found :+ RunOptions.Model(role, model)
        }
        .map(models =>
          RunOptions(
            fix = value.fix.map(switch),
            rounds = value.rounds.map(RunOptions.Count.lift.carried(_)),
            title = value.title.map(RunOptions.Text.lift.carried(_)),
            kind = value.kind.map(RunOptions.Text.lift.carried(_)),
            query = value.query.map(RunOptions.Text.lift.carried(_)),
            topics = value.topics.map(_.map(RunOptions.Text.lift.carried(_))),
            tags = value.tags.map(_.map(RunOptions.Text.lift.carried(_))),
            modelFor = models,
            notes = RunOptions.Text.notes(value.notes.toVector.flatten.map(RunOptions.Text.lift.carried(_))),
            chainReview = value.chainReview.map(switch),
            minSources = value.minSources.map(RunOptions.Count.lift.carried(_)),
            maxArticles = value.maxArticles.map(RunOptions.Count.lift.carried(_)),
            autoIngest = value.autoIngest.map(RunOptions.Count.lift.carried(_)),
            hint = value.hint.map(RunOptions.Hint.lift.carried(_)),
            subGoals = value.subGoals.map(RunOptions.Count.lift.carried(_)),
            oaBacklog = value.oaBacklog.map(switch)
          )
        )
    }

  def started(asked: RunInfo.Start, document: RunJobs.Document): Either[Problems, RunJobs.Document] =
    if asked.fix.isEmpty && asked.rounds.isEmpty && asked.title.isEmpty && asked.kind.isEmpty &&
      asked.query.isEmpty && asked.topics.isEmpty && asked.tags.isEmpty && asked.modelFor.isEmpty
    then Right(document)
    else merged(asked, document)

  private def merged(asked: RunInfo.Start, document: RunJobs.Document): Either[Problems, RunJobs.Document] =
    for
      value <- decoded(document)
      models <- asked.modelFor.fold[Either[Problems, Option[Vector[WireOptions.Model]]]](Right(value.modelFor)) {
        overrides =>
          overrides
            .foldLeft[Either[Problems, Vector[WireOptions.Model]]](Right(Vector.empty)) { (before, next) =>
              for
                found <- before
                role <- AgentRole
                  .named(Text.role(next.role))
                  .toRight(
                    NonEmptyVector.one(RunOptions.Refused.UnknownRole(RunOptions.Text.lift.carried(next.role)))
                  )
                _ <- Either.cond(
                  !found.exists(previous => Text.role(previous.role) == role.name),
                  (),
                  NonEmptyVector.one(RunOptions.Refused.DuplicateRole(role))
                )
                chain <- Chain.Spec.chain(Chain.Spec.lift.carried(next.model))
                _ <- Either.cond(chain.models.nonEmpty, (), NonEmptyVector.one(RunOptions.Refused.Unreadable))
              yield found :+ WireOptions.Model(RunInfo.Role.lift.carried(role.name), next.model)
            }
            .map(Some(_))
      }
      merged = value
        .modify(_.fix)
        .setTo(asked.fix.orElse(value.fix))
        .modify(_.rounds)
        .setTo(asked.rounds.orElse(value.rounds))
        .modify(_.title)
        .setTo(asked.title.fold(value.title)(Text.clean))
        .modify(_.kind)
        .setTo(asked.kind.fold(value.kind)(Text.kind))
        .modify(_.query)
        .setTo(asked.query.fold(value.query)(Text.clean))
        .modify(_.topics)
        .setTo(asked.topics.fold(value.topics)(Text.list))
        .modify(_.tags)
        .setTo(asked.tags.fold(value.tags)(Text.list))
        .modify(_.modelFor)
        .setTo(models)
      written = RunJobs.Document.lift.carried(Text.of(writeToString(merged)))
      _ <- read(written)
    yield written

  private def decoded(document: RunJobs.Document): Either[Problems, WireOptions] =
    try
      Option(readFromString[WireOptions](Text.raw(document)))
        .toRight(NonEmptyVector.one(RunOptions.Refused.Unreadable))
    catch case _: JsonReaderException => Left(NonEmptyVector.one(RunOptions.Refused.Unreadable))

  private def switch(value: WireOptions.Switch): RunOptions.Switch =
    if value == WireOptions.Switch(literal = true) then RunOptions.Switch.On else RunOptions.Switch.Off

  private object Text extends Newtype[String, Pure]:
    private[RunOptionsParser] def of(text: String): T = carry(text)
    private[RunOptionsParser] def raw(document: RunJobs.Document): String = unwrap(lift.carried(document))
    private[RunOptionsParser] def clean(value: RunInfo.Text): Option[RunInfo.Text] =
      val text = unwrap(lift.carried(value)).trim
      Option.when(text.nonEmpty)(RunInfo.Text.lift.carried(carry(text)))
    private[RunOptionsParser] def kind(value: RunInfo.Text): Option[RunInfo.Text] =
      clean(RunInfo.Text.lift.carried(carry(unwrap(lift.carried(value)).toLowerCase(Locale.ROOT))))
    private[RunOptionsParser] def list(values: Vector[RunInfo.Text]): Option[Vector[RunInfo.Text]] =
      val cleaned = values.flatMap(clean).distinct
      Option.when(cleaned.nonEmpty)(cleaned)
    def role(value: RunInfo.Role): AgentRole.Name =
      AgentRole.Name.lift.carried(carry(unwrap(lift.carried(value)).trim.toLowerCase(Locale.ROOT)))
