package com.histmersion
package domain.automation.autopilot

import domain.automation.approvals.{ApprovalService, DecisionState}
import domain.automation.managers.Manager
import domain.automation.subjects.{Goal, Subject}
import domain.kernel.problem.Problems

import java.time.Duration

object AutopilotProgress:
  final case class Facts(
      slug: Goal.Slug,
      title: Goal.Title,
      stage: Goal.Status,
      parent: Option[Goal.Slug],
      sources: AutopilotPolicy.Count,
      articles: Vector[Subject]
  ) derives CanEqual

  final case class Row(
      slug: Goal.Slug,
      title: Goal.Title,
      stage: Goal.Status,
      parent: Option[Goal.Slug],
      managers: Vector[Manager],
      sources: AutopilotPolicy.Count,
      articles: AutopilotPolicy.Count,
      openApprovals: AutopilotPolicy.Count,
      lastActivity: Option[Manager.Time],
      doneLastWeek: AutopilotPolicy.Count,
      open: AutopilotPolicy.Count,
      eta: Option[AutopilotPolicy.Days]
  ) derives CanEqual

  trait Goals:
    def facts: Either[Problems, Vector[Facts]]

  object Goals:
    def none: Goals = new Goals:
      def facts: Either[Problems, Vector[Facts]] = Right(Vector.empty)

  def window: Duration = Duration.ofDays(7)

  def since(now: Manager.Time): Manager.Time = Manager.Time.before(now, window)

  def rows(
      goals: Vector[Facts],
      managers: Vector[Manager],
      pace: Vector[Manager.Pace],
      approvals: Vector[ApprovalService.Record]
  ): Vector[Row] =
    val paced = pace.map(found => found.manager -> found).toMap
    val openBySubject = approvals
      .filter(_.state == DecisionState.Open)
      .groupMapReduce(_.proposed.subject)(_ => 1)(_ + _)
    goals.sortBy(_.slug)(using Goal.Slug.listed).map { goal =>
      val mine = managers.filter(_.goal.contains(goal.slug)).sortBy(_.id)(using Manager.Id.collated)
      val counted = mine.flatMap(manager => paced.get(manager.id))
      val open = AutopilotPolicy.Count.of(Manager.Pace.Count.number(Manager.Pace.Count.total(counted.map(_.open))))
      val done = AutopilotPolicy.Count.of(Manager.Pace.Count.number(Manager.Pace.Count.total(counted.map(_.done))))
      val subjects = Subject.lift.carried(goal.slug) +: goal.articles.distinct
      Row(
        slug = goal.slug,
        title = goal.title,
        stage = goal.stage,
        parent = goal.parent,
        managers = mine,
        sources = goal.sources,
        articles = AutopilotPolicy.Count.size(goal.articles.distinct),
        openApprovals = AutopilotPolicy.Count.of(subjects.map(subject => openBySubject.getOrElse(subject, 0)).sum),
        lastActivity = counted.flatMap(_.last).maxOption,
        doneLastWeek = done,
        open = open,
        eta = AutopilotPolicy.etaDays(open = open, doneLastWeek = done)
      )
    }
