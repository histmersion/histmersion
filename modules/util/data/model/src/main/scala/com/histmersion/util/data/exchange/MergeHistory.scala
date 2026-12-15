package com.histmersion
package util.data.exchange

import domain.kernel.database.{ReadTx, Transactor}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.database.SharedState
import util.identity.Record

trait MergeHistory:
  def snapshot: Either[Problems, MergeHistory.State]

object MergeHistory:
  final case class State(
      ledger: Map[Id[Record], MergePlanner.LedgerEntry],
      remembered: Map[PlanQuestions.Id, PlanQuestions.Choice]
  ) derives CanEqual

  object State:
    def empty: State = State(Map.empty, Map.empty)

  trait Repository:
    def snapshot(using ReadTx): Either[Problems, State]

  def apply(transactor: Transactor, repository: Repository): MergeHistory = Implementation(transactor, repository)

  final private class Implementation(transactor: Transactor, repository: Repository) extends MergeHistory:
    def snapshot: Either[Problems, State] = transactor.read(repository.snapshot)

  final class InMemory(state: SharedState[State]) extends MergeHistory:
    def snapshot: Either[Problems, State] = Right(state.get())
