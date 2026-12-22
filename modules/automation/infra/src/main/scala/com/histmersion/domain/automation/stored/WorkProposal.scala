package com.histmersion
package domain.automation.stored

import domain.automation.approvals.ApprovalService
import domain.automation.subjects.{Approval, OpenWork, Subject}
import kernel.boundary.json.NewtypeJson.given

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, JsonReaderException}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec

final case class WorkProposal(evidence: Option[OpenWork.Text], quote: Option[OpenWork.Text])
    derives KindlingsJsonValueCodec

object WorkProposal:
  final case class Source(
      kind: Approval.Kind,
      citekey: Subject,
      status: Option[OpenWork.Text],
      edgeKind: Option[OpenWork.Text],
      target: Option[Subject],
      evidence: Option[OpenWork.Text],
      quote: Option[OpenWork.Text]
  ) derives KindlingsJsonValueCodec

  def proposal(document: String): Option[ApprovalService.SourceProposal] =
    try
      val value = readFromString[Source](document)
      Some(
        ApprovalService.SourceProposal(
          value.kind,
          value.citekey,
          status = value.status,
          edgeKind = value.edgeKind,
          target = value.target,
          evidence = value.evidence,
          quote = value.quote
        )
      )
    catch case _: JsonReaderException => None
  final case class Manager(autoApprove: Option[OpenWork.Flag]) derives KindlingsJsonValueCodec
  def checked(document: String): Option[Option[OpenWork.Flag]] =
    try Some(readFromString[Manager](document).autoApprove)
    catch case _: JsonReaderException => None
  final case class Plan(
      goal: Subject,
      rationale: OpenWork.Text,
      subGoals: Vector[SubGoal],
      queries: Vector[OpenWork.Text],
      works: Vector[Work],
      dropped: Vector[OpenWork.Text]
  ) derives KindlingsJsonValueCodec:
    def domain: OpenWork.Plan = OpenWork.Plan(
      goal = goal,
      rationale = rationale,
      subGoals = subGoals.map(_.domain),
      queries = queries,
      works = works.map(_.domain),
      dropped = dropped
    )
  final case class SubGoal(
      slug: Subject,
      title: OpenWork.Text,
      notes: Option[OpenWork.Text],
      tags: Vector[OpenWork.Text]
  ) derives KindlingsJsonValueCodec:
    def domain: OpenWork.SubGoal = OpenWork.SubGoal(slug, title, notes, tags)
  final case class Work(
      doi: Subject,
      title: Option[OpenWork.Text],
      year: Option[OpenWork.Number],
      authors: Vector[OpenWork.Text],
      citekey: Option[Subject],
      inCorpus: OpenWork.Flag,
      isOa: OpenWork.Flag,
      why: OpenWork.Text
  ) derives KindlingsJsonValueCodec:
    def domain: OpenWork.Work = OpenWork.Work(
      doi = doi,
      title = title,
      year = year,
      authors = authors,
      citekey = citekey,
      inCorpus = inCorpus,
      isOa = isOa,
      why = why
    )
  final case class Issue(group: OpenWork.Text, `case`: OpenWork.Text, text: OpenWork.Text, data: Option[Json])
      derives KindlingsJsonValueCodec:
    def domain: OpenWork.Issue = OpenWork.Issue(
      group = group,
      kind = `case`,
      text = text,
      actor =
        if group == OpenWork.Text("Run") && `case` == OpenWork.Text("Halted") &&
          data.flatMap(_.asObject).flatMap(_("cause")).flatMap(_.asString).contains("plan-quota")
        then OpenWork.Actor.Agents
        else OpenWork.Actor.Owner
    )

  def source(document: String): Option[WorkProposal] =
    try Some(readFromString[WorkProposal](document))
    catch case _: JsonReaderException => None
  def plan(document: String): Option[OpenWork.Plan] =
    try Option(readFromString[Plan](document)).map(_.domain)
    catch case _: JsonReaderException => None
  def issues(document: String): Option[Vector[OpenWork.Issue]] =
    try
      Some(readFromString[Vector[Issue]](document)(using summon[KindlingsJsonValueCodec[Vector[Issue]]]).map(_.domain))
    catch case _: JsonReaderException => None
