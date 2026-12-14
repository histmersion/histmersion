package com.histmersion
package domain.automation.subjects

import domain.kernel.database.Transactor
import domain.kernel.problem.Problems
import util.database.SharedState

trait SubjectService:
  def allowance(now: Autopilot.Time): Either[Problems, Autopilot.Facts]
  def goal(slug: Goal.Slug): Either[Problems, Option[Goal]]
  def links(slug: Goal.Slug): Either[Problems, Vector[Goal.Link]]
  def items(manager: Item.Manager, kind: Item.Kind, targets: Set[Subject]): Either[Problems, Map[Subject, Item]]
  def rounds(runs: Set[AgentRun.Id]): Either[Problems, Map[AgentRun.Id, AgentRun.Round]]
  def starts(runs: Set[AgentRun.Id]): Either[Problems, Map[AgentRun.Id, AgentRun.Start]]
  def goals(kind: Goal.Link.Kind, refs: Set[Subject]): Either[Problems, Map[Subject, Vector[Goal]]]
  def waiting(kinds: Set[Approval.Kind], subjects: Set[Subject]): Either[Problems, Map[Subject, Vector[Approval]]]

object SubjectService:
  def apply(transactor: Transactor, repository: Subject.Repository): SubjectService =
    Implementation(transactor = transactor, repository = repository)

  final private class Implementation(transactor: Transactor, repository: Subject.Repository) extends SubjectService:
    def allowance(now: Autopilot.Time): Either[Problems, Autopilot.Facts] = transactor.read(repository.allowance(now))
    def goal(slug: Goal.Slug): Either[Problems, Option[Goal]] = transactor.read(repository.goal(slug))
    def links(slug: Goal.Slug): Either[Problems, Vector[Goal.Link]] = transactor.read(repository.links(slug))
    def items(manager: Item.Manager, kind: Item.Kind, targets: Set[Subject]): Either[Problems, Map[Subject, Item]] =
      if targets.isEmpty then Right(Map.empty)
      else transactor.read(repository.items(manager, kind, targets)).map(Item.byTarget)

    def rounds(runs: Set[AgentRun.Id]): Either[Problems, Map[AgentRun.Id, AgentRun.Round]] =
      if runs.isEmpty then Right(Map.empty) else transactor.read(repository.steps(runs)).map(AgentRun.rounds)

    def starts(runs: Set[AgentRun.Id]): Either[Problems, Map[AgentRun.Id, AgentRun.Start]] =
      if runs.isEmpty then Right(Map.empty) else transactor.read(repository.runs(runs)).map(AgentRun.starts)

    def goals(kind: Goal.Link.Kind, refs: Set[Subject]): Either[Problems, Map[Subject, Vector[Goal]]] =
      if refs.isEmpty then Right(Map.empty) else transactor.read(repository.linked(kind, refs)).map(Goal.linked)

    def waiting(kinds: Set[Approval.Kind], subjects: Set[Subject]): Either[Problems, Map[Subject, Vector[Approval]]] =
      if kinds.isEmpty || subjects.isEmpty then Right(Map.empty)
      else transactor.read(repository.waiting(kinds, subjects)).map(Approval.waiting)

  final class InMemory(state: SharedState[SubjectState]) extends SubjectService:
    def allowance(now: Autopilot.Time): Either[Problems, Autopilot.Facts] = {
      val current = state.get()
      Right(Autopilot.facts(current.autopilot, current.items, current.ingested, now))
    }
    def goal(slug: Goal.Slug): Either[Problems, Option[Goal]] =
      Right(state.get().goals.find(_.slug == slug))
    def links(slug: Goal.Slug): Either[Problems, Vector[Goal.Link]] =
      Right(
        state.get().links.filter(_.goal == slug).distinct.sorted(using Goal.Link.listed)
      )
    def items(manager: Item.Manager, kind: Item.Kind, targets: Set[Subject]): Either[Problems, Map[Subject, Item]] =
      Right(Item.byTarget(state.get().items(manager, kind, targets)))

    def rounds(runs: Set[AgentRun.Id]): Either[Problems, Map[AgentRun.Id, AgentRun.Round]] =
      Right(AgentRun.rounds(state.get().steps(runs)))

    def starts(runs: Set[AgentRun.Id]): Either[Problems, Map[AgentRun.Id, AgentRun.Start]] =
      Right(AgentRun.starts(state.get().runs(runs)))

    def goals(kind: Goal.Link.Kind, refs: Set[Subject]): Either[Problems, Map[Subject, Vector[Goal]]] =
      Right(Goal.linked(state.get().linked(kind, refs)))

    def waiting(kinds: Set[Approval.Kind], subjects: Set[Subject]): Either[Problems, Map[Subject, Vector[Approval]]] =
      Right(Approval.waiting(state.get().waiting(kinds, subjects)))
