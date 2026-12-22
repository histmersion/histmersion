package com.histmersion
package domain.automation.agents

import api.automation.agents.{RunInfo, RunOptions as WireOptions}
import domain.automation.models.Chain
import domain.kernel.problem.Problems
import kernel.Newtype
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, JsonReaderException}
import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

object RunOptionsParser extends RunOptions.Reader:
  def read(document: RunJobs.Document): Either[Problems, RunOptions] =
    val decoded = try
      Option(readFromString[WireOptions](Text.raw(document)))
        .toRight(NonEmptyVector.one(RunOptions.Refused.Unreadable))
    catch case _: JsonReaderException => Left(NonEmptyVector.one(RunOptions.Refused.Unreadable))
    decoded.flatMap { value =>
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

  private def switch(value: WireOptions.Switch): RunOptions.Switch =
    if value == WireOptions.Switch(literal = true) then RunOptions.Switch.On else RunOptions.Switch.Off

  private object Text extends Newtype[String, Pure]:
    private[RunOptionsParser] def raw(document: RunJobs.Document): String = unwrap(lift.carried(document))
    def role(value: RunInfo.Role): AgentRole.Name =
      AgentRole.Name.lift.carried(carry(unwrap(lift.carried(value)).trim.toLowerCase(Locale.ROOT)))
