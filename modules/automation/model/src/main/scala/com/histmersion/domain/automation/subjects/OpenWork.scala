package com.histmersion
package domain.automation.subjects

import domain.kernel.creator.Creator
import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Instant

object OpenWork:
  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    def preferred(primary: Text, fallback: Text): Text = if unwrap(primary).nonEmpty then primary else fallback
  type Time = Time.T
  object Time extends Newtype[Instant, Pure]
  type Number = Number.T
  object Number extends Newtype[Int, Pure]
  type ApprovalId = ApprovalId.T
  object ApprovalId extends Newtype[Long, Pure]
  type Flag = Flag.T
  object Flag extends Newtype[Boolean, Pure]

  enum Actor derives CanEqual:
    case Owner, Agents

  final case class Plan(
      goal: Subject,
      rationale: Text,
      subGoals: Vector[SubGoal],
      queries: Vector[Text],
      works: Vector[Work],
      dropped: Vector[Text]
  ) derives CanEqual
  final case class SubGoal(slug: Subject, title: Text, notes: Option[Text], tags: Vector[Text]) derives CanEqual
  final case class Work(
      doi: Subject,
      title: Option[Text],
      year: Option[Number],
      authors: Vector[Text],
      citekey: Option[Subject],
      inCorpus: Flag,
      isOa: Flag,
      why: Text
  ) derives CanEqual

  final case class Decision(
      id: ApprovalId,
      run: Option[AgentRun.Id],
      kind: Approval.Kind,
      citekey: Option[Subject],
      status: Option[Text],
      current: Option[Text],
      edgeKind: Option[Text],
      target: Option[Subject],
      evidence: Option[Text],
      quote: Option[Text],
      note: Option[Text],
      result: Option[Text],
      created: Time,
      decided: Option[Time],
      subject: Option[Subject],
      plan: Option[Plan],
      creator: Creator,
      checked: Option[Flag],
      payload: Option[Proposal]
  )
  final case class Task(id: Number, text: Text, actor: Actor, creator: Creator, goal: Option[Goal.Slug])
  final case class Issue(group: Text, kind: Text, text: Text, actor: Actor)
  final case class Paused(
      run: AgentRun.Id,
      pipeline: Text,
      cause: Option[Issue],
      resumes: Option[Time],
      updated: Time,
      created: Time,
      actor: Actor
  )
  final case class Snapshot(decisions: Vector[Decision], tasks: Vector[Task], runs: Vector[Paused])
  object Snapshot:
    def empty: Snapshot = Snapshot(Vector.empty, Vector.empty, Vector.empty)
    def ordered(snapshot: Snapshot): Snapshot =
      Snapshot(
        snapshot.decisions
          .sortBy(d => (d.created, d.id))(using summon[Ordering[(Time, ApprovalId)]].reverse)
          .take(1000),
        snapshot.tasks.sortBy(_.id),
        snapshot.runs.sortBy(r => (r.updated, r.created, Goal.Slug.lift.carried(r.run)))(using
          Ordering.Tuple3(using summon[Ordering[Time]], summon[Ordering[Time]], Goal.Slug.listed)
        )
      )

  trait Repository:
    def read(now: Time)(using ReadTx): Either[Problems, Snapshot]
