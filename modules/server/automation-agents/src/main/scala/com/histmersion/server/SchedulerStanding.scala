package com.histmersion
package server

import domain.automation.agents.{RunService, StepJournal}
import domain.automation.managers.Manager
import domain.automation.models.{Admissions, Price, Spend, Spending}
import domain.automation.scheduler.Snapshot
import domain.kernel.problem.Problems
import util.jobs.RunJobs

import hearth.kindlings.optics.syntax.*

import java.time.{Clock, Duration}
import java.time.temporal.ChronoUnit

final class SchedulerStanding(
    admissions: Admissions,
    journal: Option[StepJournal],
    dailyCap: Option[Manager.Config.Usd],
    clock: Clock
):
  def of(managers: Vector[Manager], runs: Vector[RunService.Record]): Either[Problems, Snapshot.Standing] =
    spentToday(managers, runs).map(spent =>
      Snapshot.Standing.open
        .modify(_.budget)
        .setTo(budget)
        .modify(_.spentToday)
        .setTo(spent)
        .modify(_.dailyCap)
        .setTo(dailyCap)
    )

  private def budget: Snapshot.Budget =
    val reached = admissions
      .standing(Spend.At.now(clock))
      .exists(standing =>
        (standing.cap.key == Spending.daily || standing.cap.key == Spending.monthly) &&
          standing.reach == Admissions.Reach.Reached
      )
    if reached then Snapshot.Budget.Reached else Snapshot.Budget.Open

  private def spentToday(
      managers: Vector[Manager],
      runs: Vector[RunService.Record]
  ): Either[Problems, Map[Manager.Id, Price.Usd]] =
    val now = clock.instant()
    val today = Duration.between(now.truncatedTo(ChronoUnit.DAYS), now)
    val capped = managers.filter(manager => manager.config.dailyUsd.orElse(dailyCap).nonEmpty).map(_.id).toSet
    val todays = runs.filter(record =>
      record.row.specification.manager.exists(id => capped.contains(Manager.Id.lift.rewrapped(id))) &&
        RunJobs.Stamp.elapsed(since = record.row.created, now = RunJobs.Stamp.now(clock)).compareTo(today) <= 0
    )
    journal.fold[Either[Problems, Map[Manager.Id, Price.Usd]]](Right(Map.empty)) { steps =>
      steps
        .summaries(todays.map(_.row.id))
        .map(summaries =>
          todays.foldLeft(Map.empty[Manager.Id, Price.Usd])((kept, record) =>
            record.row.specification.manager.fold(kept) { id =>
              val manager = Manager.Id.lift.rewrapped(id)
              val cost = summaries.get(record.row.id).map(_.cost).toVector
              kept.updated(manager, Price.Usd.total(kept.get(manager).toVector ++ cost))
            }
          )
        )
    }
