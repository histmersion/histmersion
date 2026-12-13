package com.histmersion
package domain.automation.subjects

import domain.kernel.database.Transactor
import domain.kernel.problem.Problems

import java.util.concurrent.atomic.AtomicReference

trait OpenWorkService:
  def read(now: OpenWork.Time): Either[Problems, OpenWork.Snapshot]

object OpenWorkService:
  def apply(transactor: Transactor, repository: OpenWork.Repository): OpenWorkService =
    Implementation(transactor, repository)

  final private class Implementation(transactor: Transactor, repository: OpenWork.Repository) extends OpenWorkService:
    def read(now: OpenWork.Time): Either[Problems, OpenWork.Snapshot] = transactor.read(repository.read(now))

  final class InMemory(state: AtomicReference[OpenWork.Snapshot]) extends OpenWorkService:
    def read(now: OpenWork.Time): Either[Problems, OpenWork.Snapshot] =
      val snapshot = state.get()
      Right(
        OpenWork.Snapshot.ordered(
          OpenWork.Snapshot(
            snapshot.decisions,
            snapshot.tasks,
            snapshot.runs.filter(_.resumes.forall(at => summon[Ordering[OpenWork.Time]].gt(at, now)))
          )
        )
      )
