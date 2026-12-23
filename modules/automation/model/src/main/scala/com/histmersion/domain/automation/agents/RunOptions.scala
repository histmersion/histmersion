package com.histmersion
package domain.automation.agents

import domain.automation.models.Chain
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.jobs.RunJobs

import io.github.iltotore.iron.constraint.any.Pure

final case class RunOptions(
    fix: Option[RunOptions.Switch],
    rounds: Option[RunOptions.Count],
    title: Option[RunOptions.Text],
    kind: Option[RunOptions.Text],
    query: Option[RunOptions.Text],
    topics: Option[Vector[RunOptions.Text]],
    tags: Option[Vector[RunOptions.Text]],
    modelFor: Vector[RunOptions.Model],
    notes: Vector[RunOptions.Text],
    chainReview: Option[RunOptions.Switch],
    minSources: Option[RunOptions.Count],
    maxArticles: Option[RunOptions.Count],
    autoIngest: Option[RunOptions.Count],
    hint: Option[RunOptions.Hint],
    subGoals: Option[RunOptions.Count],
    oaBacklog: Option[RunOptions.Switch]
) derives CanEqual:
  def model(role: AgentRole): Option[Chain] = modelFor.find(_.role == role).map(_.model)

object RunOptions:
  trait Reader:
    def read(document: RunJobs.Document): Either[Problems, RunOptions]

  trait Writer:
    def written(options: RunOptions): RunJobs.Document

  def none: RunOptions = RunOptions(
    fix = None,
    rounds = None,
    title = None,
    kind = None,
    query = None,
    topics = None,
    tags = None,
    modelFor = Vector.empty,
    notes = Vector.empty,
    chainReview = None,
    minSources = None,
    maxArticles = None,
    autoIngest = None,
    hint = None,
    subGoals = None,
    oaBacklog = None
  )

  final case class Model(role: AgentRole, model: Chain) derives CanEqual

  enum Switch derives CanEqual:
    case On, Off

  type Count = Count.T
  object Count extends Newtype[Int, Pure]
  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    def notes(values: Vector[Text]): Vector[Text] =
      values.map(value => carry(unwrap(value).trim)).filter(value => unwrap(value).nonEmpty)
  type Hint = Hint.T
  object Hint extends Newtype[Long, Pure]

  enum Refused extends Problem derives CanEqual:
    case Unreadable
    case UnknownRole(role: Text)
    case DuplicateRole(role: AgentRole)
    case NoModel(role: AgentRole)
    def outcome: Outcome = this match
      case Unreadable | UnknownRole(_) | DuplicateRole(_) => Outcome.Usage
      case NoModel(_)                                     => Outcome.Unavailable
