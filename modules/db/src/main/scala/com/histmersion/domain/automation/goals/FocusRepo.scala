package com.histmersion
package domain.automation.goals

import com.augustnagro.magnum.*
import com.histmersion.util.database.given
import com.histmersion.util.database.NewtypeColumns.given
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.domain.automation.Goal
import com.histmersion.domain.GoalFocus
import com.histmersion.util.database.Timestamps
import com.histmersion.util.database.Unused
import com.histmersion.lint.{atBoundary, BoundaryKind}
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.TwoCases

/** The autopilot's focus (V098, docs/research-process-managers.md "As built: the focus"): one `goal_focus` row per goal
  * it touched or a person pinned (active now, since and why; when and why it last left; a person's pin and priority), a
  * person's override of the cap, and the few aggregate reads the focus needs for every goal at once. The items' holds
  * themselves are in [[ManagerRepo]] (they are items).
  */
@tolerated(LintRule.Visibility, "pending G11 (what only its (sub)domain names is package-private)")
@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
@atBoundary(BoundaryKind.Sql, "reads and writes the focus tables and their row codecs")
object FocusRepo:

  /** A goal with what the focus recorded about it. */
  final case class GoalRow(
      slug: GoalRow.Slug,
      title: GoalRow.Title,
      parent: Option[GoalRow.Parent],
      status: GoalRow.Status,
      createdAt: GoalRow.CreatedAt,
      active: GoalRow.Active,
      pinned: GoalRow.Pinned,
      priority: GoalRow.Priority,
      since: Option[GoalRow.Since],
      why: Option[GoalFocus.Rationale],
      leftAt: Option[GoalRow.LeftAt],
      leftWhy: Option[GoalFocus.Rationale]
  ) derives DbCodec

  object GoalRow:
    type Slug = Slug.T
    object Slug extends Newtype[String, Pure]
    type Title = Title.T
    object Title extends Newtype[String, Pure]
    type Parent = Parent.T
    object Parent extends Newtype[String, Pure]
    export Goal.Status.Wire as Status
    type CreatedAt = CreatedAt.T
    object CreatedAt extends Newtype[String, Pure]
    enum Active derives CanEqual:
      case Active, Inactive
    object Active extends TwoCases[Active]:
      extension (active: Active) def active: Boolean = active == Active
    enum Pinned derives CanEqual:
      case Pinned, Unpinned
    object Pinned extends TwoCases[Pinned]:
      extension (pinned: Pinned) def pinned: Boolean = pinned == Pinned
    type Priority = Priority.T
    object Priority extends Newtype[Int, Pure]
    type Since = Since.T
    object Since extends Newtype[String, Pure]
    type LeftAt = LeftAt.T
    object LeftAt extends Newtype[String, Pure]

  def goals()(using DbCon): List[GoalRow] =
    sql"""SELECT g.slug, g.title, g.parent_slug, g.status, ${Timestamps.isoSeconds(sql"g.created_at")},
                       coalesce(f.active, false), coalesce(f.pinned, false), coalesce(f.priority, 0),
                       ${Timestamps.isoSeconds(sql"f.since")}, f.why, ${Timestamps.isoSeconds(
        sql"f.left_at"
      )}, f.left_why
                FROM goals g LEFT JOIN goal_focus f ON f.slug = g.slug ORDER BY g.slug"""
      .query[GoalRow]
      .run()
      .toList

  /** One open model-using item of a seeding manager, a watcher or the review manager: `goals` = its manager's goal, or
    * (a review item) the goals its article is linked to; `personHeld` = held by a person (not for an approval, not by
    * the focus) or its manager paused; `approval` = the OPEN approval it waits for (held for it, or its run waits for
    * it), its kind, and the manager's `autoApprove` setting.
    */
  final case class WorkRow(
      id: WorkRow.Id,
      managerId: WorkRow.ManagerId,
      managerKind: WorkRow.ManagerKind,
      kind: WorkRow.Kind,
      target: WorkRow.Target,
      status: WorkRow.Status,
      person: WorkRow.Person,
      focusHeld: WorkRow.FocusHeld,
      personHeld: WorkRow.HeldByPerson,
      approval: Option[WorkRow.Approval],
      approvalKind: Option[WorkRow.ApprovalKind],
      autoApprove: Option[WorkRow.AutoApprove],
      goals: List[WorkRow.Goals]
  ) derives DbCodec

  object WorkRow:
    type Id = Id.T
    object Id extends Newtype[Long, Pure]
    type ManagerId = ManagerId.T
    object ManagerId extends Newtype[String, Pure]
    type ManagerKind = ManagerKind.T
    object ManagerKind extends Newtype[String, Pure]
    type Kind = Kind.T
    object Kind extends Newtype[String, Pure]
    type Target = Target.T
    object Target extends Newtype[String, Pure]
    type Status = Status.T
    object Status extends Newtype[String, Pure]
    enum Person derives CanEqual:
      case ForPerson, ForModel
    object Person extends TwoCases[Person]:
      extension (person: Person) def person: Boolean = person == ForPerson
    enum FocusHeld derives CanEqual:
      case Held, Free
    object FocusHeld extends TwoCases[FocusHeld]:
      extension (focusHeld: FocusHeld) def focusHeld: Boolean = focusHeld == Held
    enum HeldByPerson derives CanEqual:
      case Held, Free
    object HeldByPerson extends TwoCases[HeldByPerson]:
      extension (personHeld: HeldByPerson) def personHeld: Boolean = personHeld == Held
    type Approval = Approval.T
    object Approval extends Newtype[Long, Pure]
    type ApprovalKind = ApprovalKind.T
    @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
    object ApprovalKind extends Newtype[String, Pure]
    type AutoApprove = AutoApprove.T
    object AutoApprove extends Newtype[String, Pure]
    type Goals = Goals.T
    object Goals extends Newtype[String, Pure]

  @tolerated(LintRule.TotalOrder, "goal_links of one kind and one ref (l.ref = i.target): goal_slug completes the key")
  def work(using DbCon): List[WorkRow] =
    sql"""SELECT i.id, i.manager_id, m.kind, i.kind, i.target, i.status, i.origin = 'person',
                 i.status = 'held' AND i.hold->>'focus' IS NOT NULL,
                 m.state = 'paused' OR (i.status = 'held' AND i.hold->>'focus' IS NULL AND i.hold->>'untilApproval' IS NULL),
                 a.id, a.kind, m.config->>'autoApprove',
                 CASE WHEN m.goal_slug IS NOT NULL THEN ARRAY[m.goal_slug]
                      ELSE ARRAY(SELECT l.goal_slug FROM goal_links l WHERE l.kind = 'article' AND l.ref = i.target
                                 ORDER BY l.goal_slug) END
          FROM manager_items i
          JOIN agent_managers m ON m.id = i.manager_id
          LEFT JOIN jobs j ON j.id = i.run_id
          LEFT JOIN LATERAL (
            SELECT a.id, a.kind FROM approvals a
            WHERE a.state = 'open'
              AND ((i.status = 'held' AND a.id::text = i.hold->>'untilApproval')
                   OR (i.status = 'active' AND j.status = 'waiting' AND a.job_id = i.run_id))
            ORDER BY a.id DESC LIMIT 1) a ON true
          WHERE i.status IN ('pending', 'held', 'active') AND m.state <> 'stopped'
            AND m.kind IN ('seed', 'watch', 'review') AND i.kind NOT IN ('oa-ingest', 'currency-check')
          ORDER BY i.id""".query[WorkRow].run().toList

  /** Per goal: its seeding manager's approved articles not compiled yet (pending, held, active). */
  def compileOpen(using DbCon): Map[Goal.Slug, RowCount] =
    sql"""SELECT m.goal_slug, count(*)::int FROM manager_items i JOIN agent_managers m ON m.id = i.manager_id
          WHERE m.kind = 'seed' AND m.goal_slug IS NOT NULL AND i.kind = 'article-compile'
            AND i.status IN ('pending', 'held', 'active')
          GROUP BY m.goal_slug"""
      .query[(String, Int)]
      .run()
      .map((goal, n) => Goal.Slug.assume(goal) -> RowCount(n))
      .toMap

  /** Per goal: the outcome of its LAST settled model-using item when that one stopped or failed (a goal whose newest
    * settled item is done has no stop to report).
    */
  def lastStops()(using DbCon): Map[Goal.Slug, GoalFocus.Rationale] =
    sql"""SELECT goal, outcome FROM (
            SELECT DISTINCT ON (m.goal_slug) m.goal_slug AS goal, i.status, coalesce(i.outcome, i.status) AS outcome
            FROM manager_items i JOIN agent_managers m ON m.id = i.manager_id
            WHERE m.goal_slug IS NOT NULL AND i.kind NOT IN ('oa-ingest', 'currency-check')
              AND i.status IN ('done', 'stopped', 'failed')
            ORDER BY m.goal_slug, i.updated_at DESC, i.id DESC) t
          WHERE status IN ('stopped', 'failed')"""
      .query[(String, String)]
      .run()
      .map((goal, why) => Goal.Slug.assume(goal) -> GoalFocus.Rationale(s"$why"))
      .toMap

  /** Open goal-plan approvals (what a person has to decide). */
  def openGoalPlans(using DbCon): RowCount =
    (
      RowCount(
        sql"SELECT count(*)::int FROM approvals WHERE kind = 'goal-plan' AND state = 'open'".query[Int].run().head
      )
    )

  /** Per goal: its sources (goal links of kind source). */
  def sourceCounts()(using DbCon): Map[Goal.Slug, RowCount] =
    sql"""SELECT goal_slug, count(*)::int FROM goal_links WHERE kind = 'source' GROUP BY goal_slug"""
      .query[(String, Int)]
      .run()
      .map((goal, n) => Goal.Slug.assume(goal) -> RowCount(n))
      .toMap

  /** The goals linked to each of `refs` by a link of `kind` (source: a citekey, article: a slug). */
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  @tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
  def goalsOf(kind: Goal.LinkKind.Wire, refs: List[com.histmersion.api.automation.Goal.Plans.GoalLink.Ref])(using
      DbCon
  ): Map[com.histmersion.api.automation.Goal.Plans.GoalLink.Ref, List[Goal.Slug]] =
    if refs.isEmpty then Map.empty
    else
      val texts: List[String] = refs.map(_.value)
      sql"""SELECT ref, goal_slug FROM goal_links WHERE kind = $kind AND ref = ANY($texts::text[]) ORDER BY ref, goal_slug"""
        .query[(String, String)]
        .run()
        .toList
        .groupMap(row => com.histmersion.api.automation.Goal.Plans.GoalLink.Ref(row._1))(row =>
          Goal.Slug.assume(row._2)
        )

  /** The targets of a manager's newest runs, newest first (what the fair order counts on from). */
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def recentTargets(managerId: WorkRow.ManagerId, n: PageSize)(using DbCon): List[WorkRow.Target] =
    sql"""SELECT target_id FROM jobs WHERE kind = 'agent' AND manager_id = $managerId AND target_id IS NOT NULL
          ORDER BY created_at DESC, id DESC LIMIT ${math.max(0, n.value)}"""
      .query[String]
      .run()
      .toList
      .map(WorkRow.Target(_))

  // ── writes ─────────────────────────────────────────────────────────────────────────────────────

  /** The goal became active now, `why`. */
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def joined(slug: Goal.Slug, why: GoalFocus.Rationale, now: java.time.Instant)(using DbCon): Unit =
    val t = now.toString
    val _ =
      sql"""INSERT INTO goal_focus (slug, active, since, why, updated_at) VALUES ($slug, true, $t::timestamptz, $why, now())
            ON CONFLICT (slug) DO UPDATE SET active = true, since = $t::timestamptz, why = $why, updated_at = now()""".update
        .run()

  /** The goal left the active set now, `why`. */
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def left(slug: Goal.Slug, why: GoalFocus.Rationale, now: java.time.Instant)(using DbCon): Unit =
    val t = now.toString
    Unused(
      sql"""UPDATE goal_focus SET active = false, left_at = $t::timestamptz, left_why = $why, updated_at = now()
            WHERE slug = $slug""".update.run(),
      Unused.Why.Idempotent
    )

  /** A person's pin. False = no such goal. */
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def pin(slug: Goal.Slug, pinned: GoalRow.Pinned)(using DbCon): Boolean =
    sql"""INSERT INTO goal_focus (slug, pinned) SELECT slug, ${pinned.pinned} FROM goals WHERE slug = $slug
          ON CONFLICT (slug) DO UPDATE SET pinned = ${pinned.pinned}, updated_at = now()""".update.run() > 0

  /** A person's priority (higher first). False = no such goal. */
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def priority(slug: Goal.Slug, n: GoalRow.Priority)(using DbCon): Boolean =
    sql"""INSERT INTO goal_focus (slug, priority) SELECT slug, $n FROM goals WHERE slug = $slug
          ON CONFLICT (slug) DO UPDATE SET priority = $n, updated_at = now()""".update.run() > 0

  /** Every goal leaves the active set (the focus is not in force any more): how many did. */
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def clearActive(why: GoalFocus.Rationale, now: java.time.Instant)(using DbCon): RowCount =
    val t = now.toString
    RowCount(
      sql"""UPDATE goal_focus SET active = false, left_at = $t::timestamptz, left_why = $why, updated_at = now()
          WHERE active""".update.run()
    )

  /** A person's cap (None = the config's). */
  def maxOverride(using DbCon): Option[GoalFocus.Settings.Max] =
    sql"SELECT max_active_goals FROM agent_autopilot WHERE id"
      .query[Option[Int]]
      .run()
      .headOption
      .flatten
      .map(GoalFocus.Settings.Max(_))

  def setMaxOverride(n: Option[GoalFocus.Settings.Max])(using DbCon): Unit =
    val _ =
      Unused(
        sql"INSERT INTO agent_autopilot (id) VALUES (true) ON CONFLICT DO NOTHING".update.run(),
        Unused.Why.Idempotent
      )
      Unused(sql"UPDATE agent_autopilot SET max_active_goals = $n WHERE id".update.run(), Unused.Why.Held)
