package com.histmersion
package domain.library.acquisition

import domain.kernel.database.Transactor
import domain.kernel.grant.{Granted, Permission}
import domain.kernel.problem.Problems
import util.database.SharedState
import util.runtime.Serial

trait AttemptService:
  def of(items: Vector[Worklist.Id])(using
      Granted[Permission.LibraryRead | Permission.LibraryWrite]
  ): Either[Problems, Map[Worklist.Id, Vector[Attempt]]]
  def record(item: Worklist.Id, attempt: Attempt, kept: Attempt.Kept)(using
      Granted.LibraryWrite
  ): Either[Problems, Unit]

object AttemptService:
  def apply(transactor: Transactor, repository: Attempt.Repository, worklist: WorklistService): AttemptService =
    Implementation(transactor, repository, worklist)

  final private class Implementation(transactor: Transactor, repository: Attempt.Repository, worklist: WorklistService)
      extends AttemptService:
    def of(items: Vector[Worklist.Id])(using
        Granted[Permission.LibraryRead | Permission.LibraryWrite]
    ): Either[Problems, Map[Worklist.Id, Vector[Attempt]]] =
      worklist
        .list(Worklist.Scope.All)
        .flatMap(all => transactor.read(repository.of(items.filter(id => all.exists(_.id == id)))))
    def record(item: Worklist.Id, attempt: Attempt, kept: Attempt.Kept)(using
        Granted.LibraryWrite
    ): Either[Problems, Unit] =
      worklist.find(item).flatMap(_ => transactor.write(repository.record(item, attempt, kept)))

  final class InMemory(state: SharedState[Map[Worklist.Id, Vector[Attempt]]], worklist: WorklistService)
      extends AttemptService:
    private val serial = Serial()
    def of(items: Vector[Worklist.Id])(using
        Granted[Permission.LibraryRead | Permission.LibraryWrite]
    ): Either[Problems, Map[Worklist.Id, Vector[Attempt]]] =
      serial {
        worklist
          .list(Worklist.Scope.All)
          .map(all => state.get().filter((id, _) => items.contains(id) && all.exists(_.id == id)))
      }
    def record(item: Worklist.Id, attempt: Attempt, kept: Attempt.Kept)(using
        Granted.LibraryWrite
    ): Either[Problems, Unit] = state.joined {
      serial {
        worklist.find(item).flatMap(_ => attempt.recordable).map { _ =>
          val before = state.get()
          val ordered =
            (attempt +: before.getOrElse(item, Vector.empty))
              .sortBy(_.attemptedAt)(using summon[Ordering[Worklist.Time]].reverse)
          state.set(before.updated(item, Attempt.Kept.first(kept, ordered)))
        }
      }
    }
