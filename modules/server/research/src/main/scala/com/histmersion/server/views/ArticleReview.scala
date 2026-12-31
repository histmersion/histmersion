package com.histmersion
package server.views

import api.kernel.Html
import api.kernel.Html.html
import api.kernel.style.Class
import api.research.articles.Review
import kernel.boundary.text.Show.shown

import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

final case class ArticleReview(review: Review):
  def line: Html =
    val goals =
      if review.goals.isEmpty then Html.empty
      else
        val what = if review.goals.size == 1 then "goal" else "goals"
        html""" <span${Html.classes(Class.Muted)}>· $what:</span> """ ++
          Html.joined(review.goals.map(ArticleReview.goal), html""" <span${Html.classes(Class.Muted)}>·</span> """)
    html"""<p${Html.classes(Class.ArticleReviewLine)}><span${Html.classes(Class.Muted)}>review:</span> ${ArticleReview
        .badge(review.badge)}$goals</p>"""

  def history: Html =
    if review.rounds.isEmpty then Html.empty
    else
      val all = review.rounds.flatMap(_.findings)
      val runs = review.rounds.map(_.run).distinct.size
      val open = all.count(_.outcome == Review.Fate.Open)
      val findings = s"${all.size.toString} ${if all.size == 1 then "finding" else "findings"}"
      val runCount = s"${runs.toString} ${if runs == 1 then "run" else "runs"}"
      val summary = s"Review history: $findings over $runCount" +
        (if open > 0 then s", ${open.toString} still open" else ", none open")
      val rounds = review.rounds.map { round =>
        val when = round.startedAt.fold(Html.empty)(at =>
          html""" <span${Html.classes(Class.Muted)}>· run started ${ArticleReview.readableUtc(at.shown)}</span>"""
        )
        val items = round.findings.map { finding =>
          val facts = Vector(Review.Label.reviewer(finding.reviewer).shown, finding.kind.shown, finding.where.shown)
            .map(_.trim)
            .filter(_.nonEmpty)
            .mkString(" · ")
          val (severity, level) = finding.severity match
            case Review.Severity.Major => ("major", Class.SevMajor)
            case Review.Severity.Minor => ("minor", Class.SevMinor)
          val outcome = finding.outcome match
            case Review.Fate.Open     => Class.OutcomeOpen
            case Review.Fate.Fixed    => Class.OutcomeFixed
            case Review.Fate.Rejected => Class.OutcomeRejected
            case Review.Fate.WontFix  => Class.OutcomeWontFix
            case Review.Fate.SetAside => Class.OutcomeSetAside
          html"""<li${Html.classes(Class.ReviewFinding, outcome)}><span${Html.classes(
              Class.ReviewSev,
              level
            )}>$severity</span> """ ++
            html"""<b>${finding.id.shown}</b> <span${Html.classes(
                Class.Muted
              )}>$facts</span> — ${finding.problem.shown}""" ++
            html"""<div${Html.classes(Class.ReviewOutcome)}>${Review.Detail.fate(finding).shown}</div></li>"""
        }
        html"<h3>Run ${round.runNumber.shown}, round ${round.round.shown}$when</h3>" ++
          html"""<ul${Html.classes(Class.ReviewFindings)}>${Html.joined(items, Html.empty)}</ul>"""
      }
      html"""<details${Html
          .classes(Class.ReviewHistory)}><summary>$summary</summary>${Html.joined(rounds, Html.empty)}</details>"""

object ArticleReview:
  private def capitalized(text: String): String = text.take(1).toUpperCase(Locale.ROOT) + text.drop(1)

  def badge(badge: Review.Badge): Html =
    val state = badge.state match
      case Review.State.Unreviewed => Class.StateUnreviewed
      case Review.State.Queued     => Class.StateQueued
      case Review.State.InReview   => Class.StateInReview
      case Review.State.Passed     => Class.StatePassed
      case Review.State.MajorsOpen => Class.StateMajorsOpen
      case Review.State.Stopped    => Class.StateStopped
    html"""<span${Html.classes(Class.JobState, Class.ReviewState, state)} title="${badge.detail.shown}">${capitalized(
        badge.label.shown
      )}</span>"""

  def goal(goal: Review.Goal): Html =
    val state = goal.status match
      case Review.Goal.Stage.Planned  => Class.StatePlanned
      case Review.Goal.Stage.Seeding  => Class.StateSeeding
      case Review.Goal.Stage.Compiled => Class.StateCompiled
      case Review.Goal.Stage.Reviewed => Class.StateReviewed
      case Review.Goal.Stage.Done     => Class.StateDone
    val status = Review.Label.stage(goal.status).shown
    val label = if goal.title.shown.trim.isEmpty then goal.slug.shown else goal.title.shown
    val segment = URLEncoder.encode(goal.slug.shown, StandardCharsets.UTF_8).replace("+", "%20")
    val meaning = s"$status: ${Review.Detail.stage(goal.status).shown}"
    html"""<a${Html.classes(Class.GoalRef)} href="/research/goals/$segment" title="${goal.slug.shown}">""" ++
      html"""<span${Html.classes(Class.JobState, Class.GoalStatus, state)} title="$meaning">${capitalized(
          status
        )}</span> $label</a>"""

  def readableUtc(text: String): String = text match
    case s"${day}T${hour}:${minute}:${_}Z" => s"$day $hour:$minute UTC"
    case other                             => other
