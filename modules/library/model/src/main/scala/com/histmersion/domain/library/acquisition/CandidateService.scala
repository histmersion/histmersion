package com.histmersion
package domain.library.acquisition

import domain.kernel.database.Transactor
import domain.kernel.grant.{Granted, Permission}
import domain.kernel.paging.Paging
import domain.kernel.problem.Problems
import util.database.SharedState
import util.runtime.Serial

import hearth.kindlings.optics.syntax.*

import java.time.Clock

trait CandidateService:
  def dois(goal: Worklist.Goal)(using
      Granted[Permission.LibraryRead | Permission.LibraryWrite]
  ): Either[Problems, Set[Candidate.Doi]]
  def list(asked: CandidateService.Asked)(using
      Granted[Permission.LibraryRead | Permission.LibraryWrite]
  ): Either[Problems, CandidateService.Page]
  def upsert(candidate: Candidate)(using Granted.LibraryWrite): Either[Problems, Candidate]
  def mark(ids: Vector[Candidate.Id], state: Candidate.State)(using
      Granted.LibraryWrite
  ): Either[Problems, Candidate.Count]
  def watches(goal: Worklist.Goal)(using
      Granted[Permission.LibraryRead | Permission.LibraryWrite]
  ): Either[Problems, Vector[Candidate.Watch]]
  def record(watch: Candidate.Watch)(using Granted.LibraryWrite): Either[Problems, Candidate.Watch]

object CandidateService:
  final case class Limits(defaultSize: Paging.Size, maximum: Paging.Size):
    def size(asked: Option[Paging.Asked]): Paging.Size =
      Paging.Size.capped(size = Paging.Asked.size(asked, defaultSize), maximum = maximum)

  final case class Asked(
      goal: Option[Worklist.Goal],
      state: Candidate.State,
      size: Paging.Size,
      offset: Candidate.Offset
  )
  final case class Count(state: Candidate.State, count: Candidate.Count)
  final case class Page(candidates: Vector[Candidate], counts: Vector[Count], next: Option[Candidate.Offset])
  final case class State(candidates: Vector[Candidate], watches: Vector[Candidate.Watch])
  object State:
    def empty: State = State(Vector.empty, Vector.empty)

  private def page(all: Vector[Candidate], asked: Asked): Page =
    val chosen = all.filter(_.state == asked.state)
    val remaining = Candidate.Offset.after(asked.offset, chosen)
    val selected = asked.size.first(remaining)
    Page(
      selected,
      Candidate.State.values.toVector.flatMap { state =>
        val found = all.filter(_.state == state)
        Option.when(found.nonEmpty)(Count(state, Candidate.Count.ofSize(found)))
      },
      Option.when(selected.size < remaining.size)(Candidate.Offset.advanced(asked.offset, selected))
    )

  def apply(transactor: Transactor, repository: Candidate.Repository, clock: Clock): CandidateService =
    Implementation(transactor, repository, clock)

  final private class Implementation(transactor: Transactor, repository: Candidate.Repository, clock: Clock)
      extends CandidateService:
    def dois(goal: Worklist.Goal)(using
        Granted[Permission.LibraryRead | Permission.LibraryWrite]
    ): Either[Problems, Set[Candidate.Doi]] = transactor.read(repository.all(Some(goal))).map(_.map(_.doi).toSet)
    def list(asked: Asked)(using Granted[Permission.LibraryRead | Permission.LibraryWrite]): Either[Problems, Page] =
      transactor.read(repository.all(asked.goal)).map(page(_, asked))
    def upsert(candidate: Candidate)(using Granted.LibraryWrite): Either[Problems, Candidate] =
      val incoming = Candidate.fresh(candidate, candidate.id, Worklist.Time.of(clock))
      transactor.write(repository.upsert(incoming))
    def mark(ids: Vector[Candidate.Id], state: Candidate.State)(using
        Granted.LibraryWrite
    ): Either[Problems, Candidate.Count] =
      transactor.write(repository.transition(ids.distinct, state))
    def watches(goal: Worklist.Goal)(using
        Granted[Permission.LibraryRead | Permission.LibraryWrite]
    ): Either[Problems, Vector[Candidate.Watch]] =
      transactor.read(repository.watches(goal))
    def record(watch: Candidate.Watch)(using Granted.LibraryWrite): Either[Problems, Candidate.Watch] =
      transactor.write(repository.record(watch.modify(_.lastRun).setTo(Some(Worklist.Time.of(clock)))))

  final class InMemory(state: SharedState[State], clock: Clock) extends CandidateService:
    private val serial = Serial()
    def dois(goal: Worklist.Goal)(using
        Granted[Permission.LibraryRead | Permission.LibraryWrite]
    ): Either[Problems, Set[Candidate.Doi]] =
      serial {
        Right(state.get().candidates.filter(_.goal == goal).map(_.doi).toSet)
      }
    def list(asked: Asked)(using Granted[Permission.LibraryRead | Permission.LibraryWrite]): Either[Problems, Page] =
      serial {
        Right(page(state.get().candidates.filter(c => asked.goal.forall(_ == c.goal)).sortBy(_.id), asked))
      }
    def upsert(candidate: Candidate)(using Granted.LibraryWrite): Either[Problems, Candidate] = state.joined {
      serial {
        val before: State = state.get()
        val incoming =
          Candidate.fresh(candidate, Candidate.Id.following(before.candidates.map(_.id)), Worklist.Time.of(clock))
        val existing = before.candidates.find(c => c.goal == incoming.goal && c.doi == incoming.doi)
        val next = existing.fold(incoming)(current => Candidate.refreshed(current = current, incoming = incoming))
        state.set(
          before
            .modify(_.candidates)
            .setTo(
              existing.fold(before.candidates :+ next)(kept =>
                before.candidates.map(c => if c.id == kept.id then next else c)
              )
            )
        )
        Right(next)
      }
    }
    def mark(ids: Vector[Candidate.Id], marked: Candidate.State)(using
        Granted.LibraryWrite
    ): Either[Problems, Candidate.Count] = state.joined {
      serial {
        val before: State = state.get()
        val found = before.candidates.filter(c => ids.contains(c.id))
        state.set(
          before
            .modify(_.candidates)
            .setTo(before.candidates.map(c => if ids.contains(c.id) then c.modify(_.state).setTo(marked) else c))
        )
        Right(Candidate.Count.ofSize(found))
      }
    }
    def watches(goal: Worklist.Goal)(using
        Granted[Permission.LibraryRead | Permission.LibraryWrite]
    ): Either[Problems, Vector[Candidate.Watch]] =
      serial {
        Right(state.get().watches.filter(_.key.goal == goal).sortBy(_.key)(using Candidate.WatchKey.listed))
      }
    def record(watch: Candidate.Watch)(using Granted.LibraryWrite): Either[Problems, Candidate.Watch] = state.joined {
      serial {
        val before: State = state.get()
        val existing = before.watches.find(_.key == watch.key)
        val next = watch
          .modify(_.watermark)
          .setTo(watch.watermark.orElse(existing.flatMap(_.watermark)))
          .modify(_.lastRun)
          .setTo(Some(Worklist.Time.of(clock)))
          .modify(_.creator)
          .setTo(existing.fold(watch.creator)(_.creator))
        state.set(before.modify(_.watches).setTo(before.watches.filterNot(_.key == next.key) :+ next))
        Right(next)
      }
    }
