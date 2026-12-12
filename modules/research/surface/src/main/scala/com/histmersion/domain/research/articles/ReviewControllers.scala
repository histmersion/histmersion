package com.histmersion
package domain.research.articles

import api.research.articles.{Review as WireReview, Slug as WireSlug}
import domain.automation.subjects.{Approval, Goal}
import domain.kernel.problem.Problems
import domain.research.articles.review.{Ledger, Review, ReviewService}

final class ReviewControllers(reviews: ReviewService):
  def review(asked: WireSlug): Either[Problems, WireReview] =
    for
      slug <- Slug.parsed(Slug.Asked.lift.carried(asked)).left.map(PutControllers.refused)
      found <- reviews.review(slug)
    yield ReviewControllers.wire(found)

object ReviewControllers:
  def wire(review: Review): WireReview =
    WireReview(
      slug = WireSlug.lift.carried(review.slug),
      badge = badge(review.badge),
      outcome = review.item.flatMap(_.outcome).map(WireReview.Outcome.lift.carried(_)),
      updatedAt = review.item.map(item => WireReview.At.toSecond(WireReview.At.lift.carried(item.updated))),
      rounds = review.rounds.map(round),
      goals = review.goals.map(goal),
      approvals = review.approvals.map(approval)
    )

  def badge(badge: Review.Badge): WireReview.Badge =
    val counts = badge.counts
    WireReview.Badge(
      state = state(badge.state),
      label = WireReview.Label.lift.carried(badge.label),
      detail = WireReview.Detail.lift.carried(badge.detail),
      openMajors = WireReview.Count.lift.carried(counts.openMajors),
      openMinors = WireReview.Count.lift.carried(counts.openMinors),
      findings = WireReview.Count.lift.carried(counts.findings),
      runs = WireReview.Count.lift.carried(counts.runs),
      round = badge.round.map(WireReview.Number.lift.carried(_))
    )

  private def state(state: Review.State): WireReview.State = state match
    case Review.State.Unreviewed => WireReview.State.Unreviewed
    case Review.State.Queued     => WireReview.State.Queued
    case Review.State.InReview   => WireReview.State.InReview
    case Review.State.Passed     => WireReview.State.Passed
    case Review.State.MajorsOpen => WireReview.State.MajorsOpen
    case Review.State.Stopped    => WireReview.State.Stopped

  private def round(round: Review.Round): WireReview.Round =
    WireReview.Round(
      run = WireReview.Run.lift.carried(round.run),
      runNumber = WireReview.Number.lift.carried(round.number),
      round = WireReview.Number.lift.carried(round.round),
      startedAt = round.started.map(start => WireReview.At.toSecond(WireReview.At.lift.carried(start))),
      findings = round.findings.map(finding)
    )

  private def finding(shown: Review.Finding): WireReview.Finding =
    val entry = shown.entry
    val found = entry.finding
    WireReview.Finding(
      id = WireReview.Finding.Id.lift.carried(found.id),
      reviewer = reviewer(found.reviewer),
      severity = severity(found.severity),
      kind = WireReview.Finding.Kind.lift.carried(found.kind),
      where = WireReview.Finding.Where.lift.carried(found.where),
      problem = WireReview.Finding.Issue.lift.carried(found.issue),
      fix = WireReview.Finding.Fix.lift.carried(found.fix),
      quote = WireReview.Finding.Quote.lift.carried(found.quote),
      outcome = fate(entry.status),
      note = WireReview.Finding.Note.written(
        entry.closed.flatMap(_.note).map(WireReview.Finding.Note.lift.carried(_))
      ),
      closedBy = entry.closed.map(closure => WireReview.Finding.Closer.lift.carried(closure.by)),
      closedRound = entry.closed.map(closure => WireReview.Number.lift.carried(closure.round)),
      closedRunNumber = shown.closedIn.map(WireReview.Number.lift.carried(_)),
      reopened = WireReview.Count.lift.carried(entry.reopened),
      deferred =
        if entry.deferred.isDefined && entry.status == Ledger.Status.Open then WireReview.Finding.Deferred.deferred
        else WireReview.Finding.Deferred.open
    )

  private def severity(severity: Ledger.Severity): WireReview.Severity = severity match
    case Ledger.Severity.Major => WireReview.Severity.Major
    case Ledger.Severity.Minor => WireReview.Severity.Minor

  private def reviewer(reviewer: Ledger.Reviewer): WireReview.Reviewer = reviewer match
    case Ledger.Reviewer.Mechanical => WireReview.Reviewer.Mechanical
    case Ledger.Reviewer.Rules      => WireReview.Reviewer.Rules
    case Ledger.Reviewer.ColdReader => WireReview.Reviewer.ColdReader
    case Ledger.Reviewer.Skeptic    => WireReview.Reviewer.Skeptic

  private def fate(status: Ledger.Status): WireReview.Fate = status match
    case Ledger.Status.Open     => WireReview.Fate.Open
    case Ledger.Status.Fixed    => WireReview.Fate.Fixed
    case Ledger.Status.Rejected => WireReview.Fate.Rejected
    case Ledger.Status.WontFix  => WireReview.Fate.WontFix
    case Ledger.Status.SetAside => WireReview.Fate.SetAside

  private def goal(goal: Goal): WireReview.Goal =
    WireReview.Goal(
      slug = WireReview.Goal.Slug.lift.carried(goal.slug),
      title = WireReview.Goal.Title.lift.carried(goal.title),
      status = status(goal.status)
    )

  private def status(status: Goal.Status): WireReview.Goal.Stage = status match
    case Goal.Status.Planned  => WireReview.Goal.Stage.Planned
    case Goal.Status.Seeding  => WireReview.Goal.Stage.Seeding
    case Goal.Status.Compiled => WireReview.Goal.Stage.Compiled
    case Goal.Status.Reviewed => WireReview.Goal.Stage.Reviewed
    case Goal.Status.Done     => WireReview.Goal.Stage.Done

  private def approval(approval: Approval): WireReview.Approval =
    WireReview.Approval(
      id = WireReview.Approval.Id.lift.carried(approval.id),
      kind = WireReview.Approval.Kind.lift.carried(approval.kind)
    )
