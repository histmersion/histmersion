package com.histmersion
package domain.automation.subjects

import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

type Subject = Subject.T

object Subject extends Newtype[String, Pure]:
  private[subjects] trait Repository:
    def allowance(now: Autopilot.Time)(using ReadTx): Either[Problems, Autopilot.Facts]
    def goal(slug: Goal.Slug)(using ReadTx): Either[Problems, Option[Goal]]
    def links(slug: Goal.Slug)(using ReadTx): Either[Problems, Vector[Goal.Link]]
    def items(manager: Item.Manager, kind: Item.Kind, targets: Set[Subject])(using
        ReadTx
    ): Either[Problems, Vector[Item]]
    def steps(runs: Set[AgentRun.Id])(using ReadTx): Either[Problems, Vector[AgentRun.Step]]
    def runs(runs: Set[AgentRun.Id])(using ReadTx): Either[Problems, Vector[AgentRun]]
    def linked(kind: Goal.Link.Kind, refs: Set[Subject])(using ReadTx): Either[Problems, Vector[Goal.Linked]]
    def waiting(kinds: Set[Approval.Kind], subjects: Set[Subject])(using ReadTx): Either[Problems, Vector[Approval]]
