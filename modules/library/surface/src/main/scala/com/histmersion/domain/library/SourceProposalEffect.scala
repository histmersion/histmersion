package com.histmersion
package domain.library

import domain.automation.approvals.ApprovalService
import domain.automation.subjects.{Approval, OpenWork, Subject}
import domain.automation.workflows.ApprovalEffect
import domain.kernel.creator.Creator
import domain.kernel.grant.{Granted, Permission}
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.library.citations.Edge
import domain.library.sources.{Patch, Source, SourceService}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

final class SourceProposalEffect(
    val subject: ApprovalEffect.Subject,
    proposals: ApprovalService.Proposals,
    sources: SourceService,
    authorizer: Authorizer
) extends ApprovalEffect.Transactional:
  def apply(
      record: ApprovalService.Record
  )(using granted: Granted[Permission.ResearchWrite], creator: Creator): Either[Problems, ApprovalService.Result] =
    authorizer
      .lend(Grant.LibraryWrite, granted.principal) {
        for
          content <- proposals.read(record)
          proposal <- content match
            case ApprovalService.Content.Source(value)                                => Right(value)
            case ApprovalService.Content.Plan(_) | ApprovalService.Content.Subject(_) => unreadable(record)
          _ <- if proposal.citekey == record.proposed.subject then Right(()) else unreadable(record)
          citekey <- Citekey.lift
            .parsed(proposal.citekey)
            .left
            .map(_ => NonEmptyVector.one(ApprovalService.Refused.Unreadable(record.id)))
          current <- sources.get(citekey)
          _ <-
            if record.proposed.details.current.forall(_.shown == current.status.toString.toLowerCase(Locale.ROOT)) then
              Right(())
            else Left(NonEmptyVector.one(SourceProposalEffect.Problem.Stale(citekey)))
          patch <- SourceProposalEffect.patch(proposal, record)
          written <- sources.patch(citekey, patch.modify(_.expected).setTo(Some(current.updated)), creator)
        yield ApprovalService.Result.lift.carried(
          SourceProposalEffect.Text.of(
            if proposal.kind == Approval.Kind("status-change") then
              s"applied: [[${written.citekey.shown}]] status → ${proposal.status.fold("?")(_.shown)}"
            else
              s"applied: edge [[${written.citekey.shown}]] ${proposal.edgeKind.fold("?")(_.shown)} [[${proposal.target.fold("?")(_.shown)}]]"
          )
        )
      }
      .flatten

  private def unreadable[A](record: ApprovalService.Record): Either[Problems, A] = Left(
    NonEmptyVector.one(ApprovalService.Refused.Unreadable(record.id))
  )

object SourceProposalEffect:
  enum Problem extends KernelProblem derives CanEqual:
    case Stale(citekey: Citekey)
    def outcome: Outcome = Outcome.Conflict

  private type Text = Text.T
  private object Text extends Newtype[String, Pure]:
    private[SourceProposalEffect] def of(value: String): Text = carry(value)

  private def patch(proposal: ApprovalService.SourceProposal, record: ApprovalService.Record): Either[Problems, Patch] =
    val askedStatus: Option[OpenWork.Text] =
      if proposal.kind == Approval.Kind("status-change") then proposal.status else None
    val status = askedStatus match
      case None       => Right(None)
      case Some(word) =>
        Source.Status.values
          .find(_.toString.toLowerCase(Locale.ROOT) == word.shown)
          .map(Some(_))
          .toRight(NonEmptyVector.one(ApprovalService.Refused.Unreadable(record.id)))
    val askedEdge: (Option[OpenWork.Text], Option[Subject]) =
      if proposal.kind == Approval.Kind("edge") then (proposal.edgeKind, proposal.target) else (None, None)
    val edge =
      askedEdge match
        case (None, None)               => Right(None)
        case (Some(kind), Some(target)) =>
          Edge.Kind.values
            .filter(kind =>
              Set(Edge.Kind.Challenges, Edge.Kind.Refutes, Edge.Kind.Updates, Edge.Kind.SupersededBy)(kind)
            )
            .find(value => value.toString.replaceAll("([a-z])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT) == kind.shown)
            .map(value =>
              Some(
                Patch.Edges(
                  add = Vector(Edge.Input(to = Edge.Name.lift.carried(target), kind = value, from = None)),
                  remove = Vector.empty
                )
              )
            )
            .toRight(NonEmptyVector.one(ApprovalService.Refused.Unreadable(record.id)))
        case (Some(_), None) | (None, Some(_)) =>
          Left(NonEmptyVector.one(ApprovalService.Refused.Unreadable(record.id)))
    for
      state <- status
      edges <- edge
      _ <-
        if record.proposed.kind == Approval.Kind("status-change") && state.isEmpty || record.proposed.kind == Approval
            .Kind("edge") && edges.isEmpty
        then Left(NonEmptyVector.one(ApprovalService.Refused.Unreadable(record.id)))
        else Right(())
    yield Patch.empty.modify(_.metadata.status).setTo(state).modify(_.edges).setTo(edges)
