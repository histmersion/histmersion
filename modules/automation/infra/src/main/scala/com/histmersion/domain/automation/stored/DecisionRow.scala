package com.histmersion
package domain.automation.stored

import domain.automation.subjects.{AgentRun, Approval, OpenWork, Subject}
import util.database.stored.StoredCreator

final case class DecisionRow(
    id: OpenWork.ApprovalId,
    run: Option[AgentRun.Id],
    kind: Approval.Kind,
    citekey: Option[Subject],
    status: Option[OpenWork.Text],
    current: Option[OpenWork.Text],
    edgeKind: Option[OpenWork.Text],
    target: Option[Subject],
    proposal: String,
    note: Option[OpenWork.Text],
    result: Option[OpenWork.Text],
    created: OpenWork.Time,
    decided: Option[OpenWork.Time],
    subject: Option[Subject],
    creator: String,
    config: Option[String]
):
  def domain: Option[OpenWork.Decision] =
    for
      creator <- StoredCreator.read(creator)
      checked <- config.fold[Option[Option[OpenWork.Flag]]](Some(None))(WorkProposal.checked)
      payload <-
        if kind == Approval.Kind("goal-plan") then
          WorkProposal.plan(proposal).map(plan => (Some(plan.rationale), Option.empty[OpenWork.Text], Some(plan), None))
        else if kind == Approval.Kind("edge") || kind == Approval.Kind("status-change") then
          WorkProposal
            .source(proposal)
            .map(source => (source.evidence, source.quote, None, None))
        else AdditionalProposal.read(kind, proposal).map(p => (p.evidence, None, None, Some(p)))
    yield OpenWork.Decision(
      id = id,
      run = run,
      kind = kind,
      citekey = citekey,
      status = status,
      current = current,
      edgeKind = edgeKind,
      target = target,
      evidence = payload._1,
      quote = payload._2,
      note = note,
      result = result,
      created = created,
      decided = decided,
      subject = subject,
      plan = payload._3,
      creator = creator,
      checked = checked,
      payload = payload._4
    )

object DecisionRow:
  type Tuple = (
      (OpenWork.ApprovalId, Option[AgentRun.Id], Approval.Kind, Option[Subject]),
      (Option[OpenWork.Text], Option[OpenWork.Text], Option[OpenWork.Text], Option[Subject]),
      (String, Option[OpenWork.Text], Option[OpenWork.Text], OpenWork.Time),
      (Option[OpenWork.Time], Option[Subject], String, Option[String])
  )
  def of(t: Tuple): DecisionRow = DecisionRow(
    id = t._1._1,
    run = t._1._2,
    kind = t._1._3,
    citekey = t._1._4,
    status = t._2._1,
    current = t._2._2,
    edgeKind = t._2._3,
    target = t._2._4,
    proposal = t._3._1,
    note = t._3._2,
    result = t._3._3,
    created = t._3._4,
    decided = t._4._1,
    subject = t._4._2,
    creator = t._4._3,
    config = t._4._4
  )
