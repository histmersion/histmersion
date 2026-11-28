package com.histmersion
package domain.automation.managers

import com.histmersion.api.automation.managers.ManagerConfig
import com.histmersion.domain.automation.managers.ReviewSettings
import com.histmersion.api.automation.managers.ManagerInfo
import com.histmersion.api.automation.managers.ManagerItem
import com.histmersion.domain.automation.managers.StepFacts
import com.histmersion.api.automation.autopilot.EngineStatus
import com.histmersion.api.automation.agents.ApprovalInfo
import com.histmersion.api.automation.agents.RunInfo
import com.histmersion.domain.automation.autopilot.Ruling
import com.histmersion.util.problem.Problem

import com.histmersion.api.automation.Agents.{Pipeline, RunState}
import com.histmersion.domain.{AutopilotPolicy, Creator}
import com.histmersion.domain.automation.approvals.ApprovalChecks
import com.histmersion.api.automation.Managers
import com.histmersion.api.automation.Managers.Kind
import com.histmersion.config.AgentsConfig
import com.histmersion.domain.IngestBacklog
import com.histmersion.domain.ManagerDefaults

import java.time.Instant
import scala.collection.mutable.Builder
import com.histmersion.api.Api
import com.histmersion.api.automation.Manager
import com.histmersion.domain.automation.Run
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.util.database.WritePermit
import com.histmersion.lint.{tolerated, LintRule}

/** A kind of manager a domain contributes (`review`, `enrich`, `seed`, `watch`): the items it drives, what a firing of
  * its cron and its selection put in its queue, the run each of its items starts, what a finished run left and what
  * follows it. The loop, the holds, the retries, the cron's timing, the settling of approvals and the hints are the
  * engine's ([[ManagerSupervisor]]), which a kind reaches through [[ManagerContext]].
  */
@tolerated(LintRule.Direction, "pending G12 (a domain names only lower places)")
@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
trait ManagerKindDefinition:
  def kind: Kind
  def creator: Creator.New

  /** The item kinds it drives: an item is evaluated, followed up and started by the kind that lists its kind. */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def items: List[ManagerContext.ItemKind] = Managers.itemKinds(kind).map(k => ManagerContext.ItemKind(k.value))

  /** The cron a new manager of this kind gets when a person names none (UTC); `None`: no cron. */
  def cron: Option[ManagerLight.Cron] = None

  /** A manager's settings when it saves none: the server's defaults for its kind. */
  def defaults(cfg: AgentsConfig, m: ManagerDefaults): ManagerConfig

  /** A manager's settings in effect: its saved config `c` over the defaults of its kind (by default the run limits,
    * failures and backoff the engine knows; a kind whose items have more to set reads them itself).
    */
  def settings(c: ManagerConfig, m: ManagerDefaults): ReviewSettings = ReviewSettings.forKind(
    io.scalaland.chimney.Transformer
      .derive[Manager.Kind, domain.automation.Manager.Kind]
      .transform(kind),
    io.scalaland.chimney.Transformer.derive[ManagerConfig, ReviewSettings.Overrides].transform(c),
    m
  )

  /** The pipeline an item of `itemKind` runs. */
  def pipelineOf(itemKind: ManagerContext.ItemKind): Pipeline

  /** What a firing of a manager's cron re-opens, one phrase each (the cron event lists them). */
  def fire(c: ManagerContext, m: ManagerInfo, now: Instant)(using WritePermit): List[ManagerKindDefinition.FirePhrase]

  /** A manager's queue filled by its own selection, below the low water or when its cron fired (`force`). */
  def refill(
      c: ManagerContext,
      m: ManagerInfo,
      now: Instant,
      force: ManagerKindDefinition.RefillForce,
      out: Builder[ManagerContext.TickLine, List[ManagerContext.TickLine]]
  )(using WritePermit): Unit =
    ()

  /** One of its items whose run settled (`st`): by default the one-run rule of [[ManagerContext.evaluateStep]] over
    * [[facts]].
    */
  def evaluate(
      c: ManagerContext,
      m: ManagerInfo,
      s: ReviewSettings,
      item: ManagerItem,
      st: RunState,
      error: Option[Problem],
      now: Instant,
      out: Builder[ManagerContext.TickLine, List[ManagerContext.TickLine]]
  )(using WritePermit)(using Creator.New): Unit = c.evaluateStep(m, s, item, st, error, now, out, this)

  /** What a DONE run of one of its items left. */
  def facts(c: ManagerContext, item: ManagerItem, run: Run.Id): StepFacts

  /** What follows one of its items once it is done. */
  def afterDone(
      c: ManagerContext,
      m: ManagerInfo,
      item: ManagerItem,
      run: Option[Run.Id],
      out: Builder[ManagerContext.TickLine, List[ManagerContext.TickLine]]
  )(using WritePermit)(using Creator.New): Unit = ()

  /** Start the next run of one of its items (`Some(manager id)` when it started), or settle it without one. */
  def dispatch(
      c: ManagerContext,
      m: ManagerInfo,
      s: ReviewSettings,
      item: ManagerItem,
      now: Instant,
      out: Builder[ManagerContext.TickLine, List[ManagerContext.TickLine]]
  )(using WritePermit)(using Creator.New): Option[ManagerLight.Id]

  /** The work its domain does at every tick besides the items, after the holds and before the crons: each with the name
    * a failure is logged under. `draining` = nothing new may start.
    */
  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  def housework(now: Instant, draining: => Boolean)(using
      WritePermit
  )(using Creator.New): List[(ManagerLight.Id, () => List[ManagerContext.TickLine])] = Nil

  // ── what a person adds, and what the kind's domain adds to the engine's figures ──────────────

  /** The target an item of `itemKind` names when a person adds one to manager `m` (an article's slug, a source's
    * citekey, the manager's goal), checked; or why it cannot be added.
    */
  def target(
      m: ManagerInfo,
      itemKind: ManagerContext.ItemKind,
      raw: ManagerItem.Target
  ): Either[Api.Error, ManagerContext.ItemTarget]

  /** A person added (or brought back) an item: what goes with it (the review kind: an infer-filter item first). */
  def added(
      c: ManagerContext,
      m: ManagerInfo,
      itemKind: ManagerContext.ItemKind,
      target: ManagerContext.ItemTarget,
      priority: ManagerContext.Priority
  )(using WritePermit): Unit = ()

  /** What a person's enqueue of this kind names: the targets to add and, for the others named, why they are skipped. */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def expand(
      c: ManagerContext,
      raw: ManagerItem.Target
  ): Either[Api.Error, (List[ManagerContext.ItemTarget], List[ManagerKindDefinition.ExpandSkipped])] = Right(
    (List(ManagerContext.ItemTarget(raw.value)), Nil)
  )

  /** Per manager of this kind: what waits in its backlog and the days it takes to drain (a watcher's ingest backlog).
    */
  def backlog(): Map[ManagerLight.Id, (IngestBacklog.Lane.Backlog, Option[IngestBacklog.DaysToDrain])] = Map.empty

  /** The autopilot's status with this kind's domain's part filled in. */
  def status(st: EngineStatus, now: Instant): EngineStatus = st

  /** What this kind's domain ingested today outside the managers' own events (the shared ingest cap counts it). */
  def ingestedToday(now: Instant): RowCount = RowCount(0)

  /** The autopilot's checks of an approval this kind's items wait for (None: not one of its kinds). */
  def judge(
      c: ApprovalChecks,
      a: ApprovalInfo,
      run: Option[RunInfo],
      mgr: Option[ManagerInfo],
      now: Instant
  ): Option[Ruling] = None

  /** Whether a job of this kind's domain is in flight that a drain waits for. */
  def busy: Boolean = false

object ManagerKindDefinition:
  type FirePhrase = FirePhrase.T
  object FirePhrase extends Newtype[String, Pure]
  type RefillForce = RefillForce.T
  object RefillForce extends Newtype[Boolean, Pure]
  type ExpandSkipped = ExpandSkipped.T
  object ExpandSkipped extends Newtype[String, Pure]
