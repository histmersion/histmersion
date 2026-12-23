package com.histmersion
package domain.research.workflows

import domain.automation.managers.Manager
import domain.automation.subjects.AgentRun
import domain.automation.workflows.ManagerKindDefinition
import domain.research.articles.Slug
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Duration

object ReviewManagerPolicy:
  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def none: Count = Count(0)
    def size(of: Iterable[?]): Count = carry(of.size)
    private[workflows] def number(count: Count): Int = unwrap(count)
    private[workflows] def positive(count: Count): Boolean = unwrap(count) > 0
    private[workflows] def reaches(count: Count, limit: Count): Boolean = unwrap(count) >= unwrap(limit)
    private[workflows] def below(count: Count, limit: Count): Boolean = unwrap(count) < unwrap(limit)
    def most(counts: Iterable[Count]): Count = carry(counts.map(unwrap).maxOption.getOrElse(0))
    private[workflows] def atLeast(count: Count, floor: Int): Count = carry(unwrap(count).max(floor))
    private[workflows] def atMost(count: Count, ceiling: Count): Count = carry(
      unwrap(count).min(unwrap(ceiling).max(1))
    )
    def less(count: Count, by: Count): Count = carry((unwrap(count) - unwrap(by)).max(0))
    def minutes(count: Count): Duration = Duration.ofMinutes(unwrap(count).toLong.max(0L))
    def days(count: Count): Duration = Duration.ofDays(unwrap(count).toLong.max(0L))
    private[workflows] def said(count: Count, one: String): String =
      val n = unwrap(count)
      if n == 1 then s"1 $one" else s"$n ${one}s"

  private[workflows] object Said extends Newtype[String, Pure]:
    private[workflows] def note(text: String): ManagerKindDefinition.Note =
      ManagerKindDefinition.Note.lift.carried(carry(text))
    private[workflows] def outcome(text: String): Manager.Item.Outcome =
      Manager.Item.Outcome.lift.carried(carry(text))
    private[workflows] def run(text: String): RunMark.Run = RunMark.Run.lift.carried(carry(text))
    private[workflows] def agentRun(text: String): AgentRun.Id = AgentRun.Id.lift.carried(carry(text))

  type Switch = Switch.T
  object Switch extends Newtype[Boolean, Pure]:
    private[workflows] def on(switch: Switch): Boolean = unwrap(switch)

  final case class Settings(
      maxRuns: Count,
      rounds: Count,
      maxRunsPerArticle: Count,
      noProgressRuns: Count,
      reopenLimit: Count,
      cooldownMinutes: Count,
      lowWater: Count,
      refillBatch: Count,
      staleAfterDays: Count,
      staleScanMinutes: Count,
      inferFilter: Switch,
      extendMinNew: Count,
      extendCooldownDays: Count,
      roundsCap: Count
  ) derives CanEqual

  def effective(defaults: Settings, config: Manager.Config): Settings =
    def count(value: Option[Manager.Config.Count], otherwise: Count): Count =
      value.fold(otherwise)(Count.lift.carried(_))
    Settings(
      maxRuns = Count.atLeast(count(config.maxRuns, defaults.maxRuns), 0),
      rounds = Count.atMost(
        count = Count.atLeast(count(config.rounds, defaults.rounds), 1),
        ceiling = defaults.roundsCap
      ),
      maxRunsPerArticle = Count.atLeast(count(config.maxRunsPerArticle, defaults.maxRunsPerArticle), 1),
      noProgressRuns = Count.atLeast(count(config.noProgressRuns, defaults.noProgressRuns), 1),
      reopenLimit = Count.atLeast(count(config.reopenLimit, defaults.reopenLimit), 1),
      cooldownMinutes = Count.atLeast(config.cooldownMinutes.fold(defaults.cooldownMinutes)(Count.lift.carried(_)), 0),
      lowWater = Count.atLeast(count(config.lowWater, defaults.lowWater), 0),
      refillBatch = Count.atLeast(count(config.refillBatch, defaults.refillBatch), 0),
      staleAfterDays = Count.atLeast(config.staleAfterDays.fold(defaults.staleAfterDays)(Count.lift.carried(_)), 0),
      staleScanMinutes = Count.atLeast(defaults.staleScanMinutes, 1),
      inferFilter = config.inferFilter.fold(defaults.inferFilter)(Switch.lift.carried(_)),
      extendMinNew = Count.atLeast(count(config.extendMinNew, defaults.extendMinNew), 0),
      extendCooldownDays = Count.atLeast(defaults.extendCooldownDays, 0),
      roundsCap = Count.atLeast(defaults.roundsCap, 1)
    )

  enum Churn derives CanEqual:
    case Churn, Progress

  final case class RunMark(
      run: RunMark.Run,
      before: Option[Count],
      after: Count,
      maxReopened: Count,
      escalated: Count,
      churn: Churn,
      pairsBefore: Option[Count],
      pairsAfter: Option[Count]
  ) derives CanEqual

  object RunMark:
    type Run = Run.T
    object Run extends Newtype[String, Pure]

  final case class Marks(
      history: Vector[RunMark],
      before: Option[Count],
      reopened: Count,
      pairsBefore: Option[Count],
      filterHits: Option[Count]
  ) derives CanEqual

  object Marks:
    def empty: Marks =
      Marks(history = Vector.empty, before = None, reopened = Count.none, pairsBefore = None, filterHits = None)

  final case class Facts(
      openMajors: Count,
      maxReopened: Count,
      escalated: Count,
      churn: Churn,
      openPairs: Option[Count]
  ) derives CanEqual

  object Facts:
    def none: Facts = Facts(
      openMajors = Count.none,
      maxReopened = Count.none,
      escalated = Count.none,
      churn = Churn.Progress,
      openPairs = None
    )

  enum Next derives CanEqual:
    case Done(outcome: ManagerKindDefinition.Note, marks: Marks)
    case Again(cooldown: Option[Duration], marks: Marks, note: ManagerKindDefinition.Note)
    case Stop(outcome: ManagerKindDefinition.Note, task: ManagerKindDefinition.Note, marks: Marks)

  private[workflows] def noProgress(history: Vector[RunMark], runs: Count): Boolean =
    val window = history.takeRight(Count.number(runs))
    window.size >= Count.number(runs) && window.headOption.zip(window.lastOption).exists { (first, last) =>
      first.before.forall(start => Count.reaches(count = last.after, limit = start))
    }

  private[workflows] def pairsStalled(history: Vector[RunMark], runs: Count): Boolean =
    val window = history.takeRight(Count.number(runs))
    window.size >= Count.number(runs) && window.headOption.zip(window.lastOption).exists { (first, last) =>
      first.pairsBefore.zip(last.pairsAfter).exists((start, end) => Count.reaches(count = end, limit = start))
    }

  def evaluated(settings: Settings, slug: Slug, attempts: Count, marks: Marks, run: RunMark.Run, facts: Facts): Next =
    val mark = RunMark(
      run = run,
      before = marks.before,
      after = facts.openMajors,
      maxReopened = facts.maxReopened,
      escalated = facts.escalated,
      churn = facts.churn,
      pairsBefore = marks.pairsBefore,
      pairsAfter = facts.openPairs
    )
    val kept = Marks(
      history = marks.history :+ mark,
      before = None,
      reopened = marks.reopened,
      pairsBefore = None,
      filterHits = marks.filterHits
    )
    val runs = settings.noProgressRuns
    val majors = Count.said(facts.openMajors, "open MAJOR")
    def stop(why: String): Next =
      Next.Stop(
        outcome = Said.note(s"stopped: $why"),
        task = Said.note(s"review manager stopped [[$slug]]: $why"),
        marks = kept
      )
    if !Count.positive(facts.openMajors) then
      Next.Done(Said.note(s"converged after ${Count.said(attempts, "run")}"), kept)
    else if facts.churn == Churn.Churn && pairsStalled(kept.history, runs) then
      stop(
        s"omission churn — every open MAJOR is a missing-critique finding and the open critique pairs did not go " +
          s"down over ${Count.said(runs, "run")}"
      )
    else if Count.positive(facts.escalated) then
      stop(s"${Count.said(facts.escalated, "MAJOR")} raised again after the fixer rejected it (escalated)")
    else if Count.reaches(count = facts.maxReopened, limit = settings.reopenLimit) then
      stop(s"a finding was reopened ${Count.number(facts.maxReopened)} times")
    else if Count.reaches(count = attempts, limit = settings.maxRunsPerArticle) then
      stop(s"$majors after ${Count.said(attempts, "run")} (max-runs-per-article)")
    else if facts.churn == Churn.Progress && noProgress(kept.history, runs) then
      stop(s"the open MAJORs did not go down over ${Count.said(runs, "run")}")
    else
      val cooldown = Option.when(Count.positive(settings.cooldownMinutes))(Count.minutes(settings.cooldownMinutes))
      val pairs = facts.openPairs.fold("")(found => s", ${Count.said(found, "open critique pair")}")
      Next.Again(
        cooldown,
        kept,
        Said.note(s"$majors$pairs after run ${Count.number(attempts)}; again")
      )

  enum Staleness derives CanEqual:
    case Gained(converged: Count, now: Count)
    case Old(days: Count)

    private[workflows] def said: String = this match
      case Gained(converged, now) =>
        s"its filter gained ${Count.said(Count.less(count = now, by = converged), "source")}"
      case Old(days) => s"last converged over ${Count.number(days)} days ago"

  def staleness(
      converged: Manager.Time,
      now: Manager.Time,
      days: Count,
      hitsThen: Option[Count],
      hitsNow: Option[Count]
  ): Option[Staleness] =
    if !Count.positive(days) then None
    else
      hitsThen
        .zip(hitsNow)
        .collect {
          case (before, after) if Count.below(count = before, limit = after) =>
            Staleness.Gained(converged = before, now = after)
        }
        .orElse(
          Option.when(Ordering[Manager.Time].lteq(Manager.Time.after(converged, Count.days(days)), now))(
            Staleness.Old(days)
          )
        )

  enum Rationale derives CanEqual:
    case OpenMajors(majors: Count)
    case NeverReviewed
    case Stale(why: Staleness)
    case NoFilter

    private[workflows] def said: String = this match
      case OpenMajors(majors) => Count.said(majors, "open MAJOR")
      case NeverReviewed      => "never reviewed"
      case Stale(why)         => s"stale: ${why.said}"
      case NoFilter           => "it records no coverage filter"

  final case class Pick(item: ManagerKindDefinition.Item, target: Slug, priority: Manager.Item.Priority, why: Rationale)
      derives CanEqual

  def review: ManagerKindDefinition.Item = ManagerKindDefinition.Item("article-review")
  def inferFilter: ManagerKindDefinition.Item = ManagerKindDefinition.Item("infer-filter")
  def extend: ManagerKindDefinition.Item = ManagerKindDefinition.Item("article-extend")

  def select(
      majors: Vector[(Slug, Count)],
      unreviewed: Vector[Slug],
      stale: Vector[(Slug, Staleness)],
      batch: Count,
      infer: Switch,
      filtered: Set[Slug],
      inferredBefore: Set[Slug]
  ): Vector[Pick] =
    val reviews =
      (majors.map((slug, count) => Pick(review, slug, Manager.Item.Priority(1), Rationale.OpenMajors(count))) ++
        unreviewed.map(slug => Pick(review, slug, Manager.Item.Priority(0), Rationale.NeverReviewed)) ++
        stale.map((slug, why) => Pick(review, slug, Manager.Item.Priority(-1), Rationale.Stale(why))))
        .distinctBy(_.target)
        .take(Count.number(batch).max(0))
    reviews.flatMap { pick =>
      val first = Option.when(Switch.on(infer) && !filtered(pick.target) && !inferredBefore(pick.target))(
        Pick(inferFilter, pick.target, pick.priority, Rationale.NoFilter)
      )
      first.toVector :+ pick
    }
