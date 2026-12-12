package com.histmersion.domain.automation.subjects

import com.histmersion.domain.kernel.database.ReadTx
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

type Subject = Subject.T

object Subject extends Newtype[String, Pure]:
  private[subjects] trait Repository:
    def items(manager: Item.Manager, kind: Item.Kind, targets: Set[Subject])(using
        ReadTx
    ): Either[Problems, Vector[Item]]
    def steps(runs: Set[AgentRun.Id])(using ReadTx): Either[Problems, Vector[AgentRun.Step]]
    def runs(runs: Set[AgentRun.Id])(using ReadTx): Either[Problems, Vector[AgentRun]]
    def linked(kind: Goal.Link.Kind, refs: Set[Subject])(using ReadTx): Either[Problems, Vector[Goal.Linked]]
    def waiting(kinds: Set[Approval.Kind], subjects: Set[Subject])(using ReadTx): Either[Problems, Vector[Approval]]
