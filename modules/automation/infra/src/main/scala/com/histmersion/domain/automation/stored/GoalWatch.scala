package com.histmersion
package domain.automation.stored

import domain.automation.goals.StoredGoal
import domain.kernel.problem.Problems
import kernel.boundary.json.NewtypeJson.given
import util.database.{DatabaseProblem, Schema}
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, JsonReaderException}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec

final case class GoalWatch(sweeps: Option[Vector[StoredGoal.ScheduleKind]], budgetUsd: Option[StoredGoal.Budget])
    derives KindlingsJsonValueCodec:
  def schedules(cron: StoredGoal.Cron): Vector[StoredGoal.Schedule] = sweeps
    .getOrElse(Vector(StoredGoal.ScheduleKind("acquisition"), StoredGoal.ScheduleKind("currency")))
    .map(kind => StoredGoal.Schedule(kind, cron, StoredGoal.Enabled(literal = true), budgetUsd))

object GoalWatch:
  def read(document: String, cron: StoredGoal.Cron): Either[Problems, Vector[StoredGoal.Schedule]] =
    try Right(readFromString[GoalWatch](document).schedules(cron))
    catch
      case _: JsonReaderException =>
        Left(NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("agent_managers"), Schema.Column("config"))))
