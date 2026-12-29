package com.histmersion
package domain.library.acquisition

import domain.kernel.database.Transactor
import domain.kernel.grant.{Granted, Permission}
import domain.kernel.problem.Problems
import util.database.SharedState

import java.time.Clock

trait WorklistService:
  def list(scope: Worklist.Scope)(using
      Granted[Permission.LibraryRead | Permission.LibraryWrite]
  ): Either[Problems, Vector[Worklist.Item]]
  def page(window: Worklist.Window)(using
      Granted[Permission.LibraryRead | Permission.LibraryWrite]
  ): Either[Problems, Worklist.Page]
  def find(id: Worklist.Id)(using
      Granted[Permission.LibraryRead | Permission.LibraryWrite]
  ): Either[Problems, Worklist.Item]
  def add(added: Worklist.Added)(using Granted.LibraryWrite): Either[Problems, Worklist.Item]
  def acquire(doi: Work.Doi, added: Worklist.Added)(using Granted.LibraryWrite): Either[Problems, Worklist.Acquired]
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
    def page(window: Worklist.Window)(using
        Granted[Permission.LibraryRead | Permission.LibraryWrite]
    ): Either[Problems, Worklist.Page] = transactor.read(repository.page(window))
    def find(id: Worklist.Id)(using
        Granted[Permission.LibraryRead | Permission.LibraryWrite]
    ): Either[Problems, Worklist.Item] =
      transactor.read(repository.find(id)).flatMap(_.toRight(Worklist.missing(id)))
    def add(added: Worklist.Added)(using Granted.LibraryWrite): Either[Problems, Worklist.Item] =
      Worklist.checked(added).flatMap(checked => transactor.write(repository.insert(checked, Worklist.Time.of(clock))))
    def acquire(doi: Work.Doi, added: Worklist.Added)(using Granted.LibraryWrite): Either[Problems, Worklist.Acquired] =
      Worklist.acquiring(doi, added).flatMap { checked =>
        transactor.write {
          for
            _ <- repository.acquiring(doi)
            items <- repository.list(Worklist.Scope.All)
            acquired <- Worklist.naming(items, doi) match
              case Some(item) => Right(Worklist.Acquired(item, Worklist.Arrival.Existing))
              case None       =>
                repository.insert(checked, Worklist.Time.of(clock)).map(Worklist.Acquired(_, Worklist.Arrival.Added))
          yield acquired
        }
      }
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
    def list(scope: Worklist.Scope)(using
        Granted[Permission.LibraryRead | Permission.LibraryWrite]
    ): Either[Problems, Vector[Worklist.Item]] =
      state.readOnly {
        Right(
          state
            .get()
            .items
            .filter(item => scope == Worklist.Scope.All || item.status == Worklist.Status.Open)
            .sortBy(_.id)
        )
      }
    def page(window: Worklist.Window)(using
        Granted[Permission.LibraryRead | Permission.LibraryWrite]
    ): Either[Problems, Worklist.Page] =
      state.readOnly(Right(Worklist.Page.of(window, state.get().items)))
    def find(
        id: Worklist.Id
    )(using Granted[Permission.LibraryRead | Permission.LibraryWrite]): Either[Problems, Worklist.Item] =
      state.readOnly {
        state.get().items.find(_.id == id).toRight(Worklist.missing(id))
      }
    def add(added: Worklist.Added)(using Granted.LibraryWrite): Either[Problems, Worklist.Item] = state.atomically {
      Worklist.checked(added).map { checked =>
        val before = state.get()
        val id = Worklist.Id.following(before.issued)
        val item = Worklist.made(id, checked, Worklist.Time.of(clock))
        state.set(State(before.items :+ item, before.issued :+ id))
        item
      }
    }
    def acquire(doi: Work.Doi, added: Worklist.Added)(using Granted.LibraryWrite): Either[Problems, Worklist.Acquired] =
      state.atomically {
        Worklist.acquiring(doi, added).flatMap { _ =>
          Worklist.naming(state.get().items, doi) match
            case Some(item) => Right(Worklist.Acquired(item, Worklist.Arrival.Existing))
            case None       => add(added).map(Worklist.Acquired(_, Worklist.Arrival.Added))
        }
      }
    def edit(id: Worklist.Id, edit: Worklist.Edit)(using Granted.LibraryWrite): Either[Problems, Worklist.Item] =
      state.atomically {
        find(id).flatMap(Worklist.edited(_, edit, Worklist.Time.of(clock))).map { item =>
          val before = state.get()
          state.set(State(before.items.map(current => if current.id == id then item else current), before.issued))
          item
        }
      }
    def remove(id: Worklist.Id)(using Granted.LibraryWrite): Either[Problems, Worklist.Item] = state.atomically {
      find(id).map { item =>
        val before = state.get()
        state.set(State(before.items.filterNot(_.id == id), before.issued))
        item
      }
    }
