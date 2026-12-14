package com.histmersion
package domain.library.acquisition

import domain.kernel.database.Transactor
import domain.kernel.grant.{Granted, Permission}
import domain.kernel.problem.Problems
import util.database.SharedState
import util.runtime.Serial

import java.time.Clock

trait WorklistService:
  def list(scope: Worklist.Scope)(using
      Granted[Permission.LibraryRead | Permission.LibraryWrite]
  ): Either[Problems, Vector[Worklist.Item]]
  def find(id: Worklist.Id)(using
      Granted[Permission.LibraryRead | Permission.LibraryWrite]
  ): Either[Problems, Worklist.Item]
  def add(added: Worklist.Added)(using Granted.LibraryWrite): Either[Problems, Worklist.Item]
  def edit(id: Worklist.Id, edit: Worklist.Edit)(using Granted.LibraryWrite): Either[Problems, Worklist.Item]
  def remove(id: Worklist.Id)(using Granted.LibraryWrite): Either[Problems, Worklist.Item]

object WorklistService:
  final case class State(items: Vector[Worklist.Item], issued: Vector[Worklist.Id])
  object State:
    def empty: State = State(Vector.empty, Vector.empty)

  def apply(transactor: Transactor, repository: Worklist.Repository, clock: Clock): WorklistService =
    Implementation(transactor, repository, clock)

  final private class Implementation(transactor: Transactor, repository: Worklist.Repository, clock: Clock)
      extends WorklistService:
    def list(scope: Worklist.Scope)(using
        Granted[Permission.LibraryRead | Permission.LibraryWrite]
    ): Either[Problems, Vector[Worklist.Item]] = transactor.read(repository.list(scope))
    def find(id: Worklist.Id)(using
        Granted[Permission.LibraryRead | Permission.LibraryWrite]
    ): Either[Problems, Worklist.Item] =
      transactor.read(repository.find(id)).flatMap(_.toRight(Worklist.missing(id)))
    def add(added: Worklist.Added)(using Granted.LibraryWrite): Either[Problems, Worklist.Item] =
      Worklist.checked(added).flatMap(checked => transactor.write(repository.insert(checked, Worklist.Time.of(clock))))
    def edit(id: Worklist.Id, edit: Worklist.Edit)(using Granted.LibraryWrite): Either[Problems, Worklist.Item] =
      transactor.write(
        repository
          .locked(id)
          .flatMap(_.toRight(Worklist.missing(id)))
          .flatMap(Worklist.edited(_, edit, Worklist.Time.of(clock)))
          .flatMap(repository.transition)
      )
    def remove(id: Worklist.Id)(using Granted.LibraryWrite): Either[Problems, Worklist.Item] = transactor.write(
      repository
        .locked(id)
        .flatMap(_.toRight(Worklist.missing(id)))
        .flatMap(item => repository.remove(id).map(_ => item))
    )

  final class InMemory(state: SharedState[State], clock: Clock) extends WorklistService:
    private val serial = Serial()
    def list(scope: Worklist.Scope)(using
        Granted[Permission.LibraryRead | Permission.LibraryWrite]
    ): Either[Problems, Vector[Worklist.Item]] =
      serial {
        Right(
          state
            .get()
            .items
            .filter(item => scope == Worklist.Scope.All || item.status == Worklist.Status.Open)
            .sortBy(_.id)
        )
      }
    def find(
        id: Worklist.Id
    )(using Granted[Permission.LibraryRead | Permission.LibraryWrite]): Either[Problems, Worklist.Item] =
      serial {
        state.get().items.find(_.id == id).toRight(Worklist.missing(id))
      }
    def add(added: Worklist.Added)(using Granted.LibraryWrite): Either[Problems, Worklist.Item] = state.joined {
      serial {
        Worklist.checked(added).map { checked =>
          val before = state.get()
          val id = Worklist.Id.following(before.issued)
          val item = Worklist.made(id, checked, Worklist.Time.of(clock))
          state.set(State(before.items :+ item, before.issued :+ id))
          item
        }
      }
    }
    def edit(id: Worklist.Id, edit: Worklist.Edit)(using Granted.LibraryWrite): Either[Problems, Worklist.Item] =
      state.joined {
        serial {
          find(id).flatMap(Worklist.edited(_, edit, Worklist.Time.of(clock))).map { item =>
            val before = state.get()
            state.set(State(before.items.map(current => if current.id == id then item else current), before.issued))
            item
          }
        }
      }
    def remove(id: Worklist.Id)(using Granted.LibraryWrite): Either[Problems, Worklist.Item] = state.joined {
      serial {
        find(id).map { item =>
          val before = state.get()
          state.set(State(before.items.filterNot(_.id == id), before.issued))
          item
        }
      }
    }
