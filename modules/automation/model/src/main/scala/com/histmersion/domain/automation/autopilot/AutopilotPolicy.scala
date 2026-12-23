package com.histmersion
package domain.automation.autopilot

import domain.automation.managers.{Cron, Manager}
import domain.automation.subjects.Goal
import domain.automation.workflows.ManagerKindDefinition
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Duration, Instant}
import java.time.temporal.ChronoUnit
import java.util.Locale

import scala.annotation.tailrec

object AutopilotPolicy:
  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def none: Count = Count(0)
    def size(of: Iterable[?]): Count = carry(of.size)
    private[autopilot] def counted(count: Count): Int = unwrap(count).max(0)
    private[autopilot] def number(count: Count): Int = unwrap(count)
    private[autopilot] def of(count: Int): Count = carry(count)

  type Hours = Hours.T
  object Hours extends Newtype[Int, Pure]:
    private[autopilot] def period(hours: Hours): Duration = Duration.ofHours(unwrap(hours).max(0).toLong)
    private[autopilot] def set(hours: Hours): Boolean = unwrap(hours) > 0

  type Days = Days.T
  object Days extends Newtype[Int, Pure]:
    private[autopilot] def period(days: Days): Duration = Duration.ofDays(unwrap(days).max(0).toLong)
    private[autopilot] def of(days: Int): Days = carry(days)

  type At = At.T
  object At extends Newtype[Instant, Pure]:
    private[autopilot] def after(at: At, period: Duration): At = carry(unwrap(at).plus(period))
    private[autopilot] def later(at: At, than: At): Boolean = unwrap(at).isAfter(unwrap(than))
    private[autopilot] def dayStart(at: At): At = carry(unwrap(at).truncatedTo(ChronoUnit.DAYS))

  enum Managed derives CanEqual:
    case Managed, Unmanaged

  enum CompileOpen derives CanEqual:
    case Open, Done

  enum Reviewed derives CanEqual:
    case Reviewed, Unreviewed

  final case class GoalFacts(
      goal: Goal.Slug,
      status: Goal.Status,
      managed: Managed,
      articles: Count,
      compileOpen: CompileOpen,
      reviewed: Reviewed,
      children: Vector[Goal.Status]
  ) derives CanEqual

  enum AdvanceWhy derives CanEqual:
    case Reviewed(articles: Count, subGoals: Count)
    case Compiled(articles: Count, subGoals: Count)
    case Managed

  final case class Advance(to: Goal.Status, why: AdvanceWhy) derives CanEqual

  private def rank(status: Goal.Status): Int = status.ordinal

  def advance(facts: GoalFacts): Option[Advance] =
    if facts.status == Goal.Status.Done then None
    else
      val own = Count.counted(facts.articles) > 0
      val subGoals = Count.size(facts.children)
      val compiled = (own || facts.children.nonEmpty) && facts.compileOpen == CompileOpen.Done &&
        facts.children.forall(child => rank(child) >= rank(Goal.Status.Compiled))
      val reviewed = compiled && (!own || facts.reviewed == Reviewed.Reviewed) &&
        facts.children.forall(child => rank(child) >= rank(Goal.Status.Reviewed))
      val target =
        if reviewed then
          Some(Advance(Goal.Status.Reviewed, AdvanceWhy.Reviewed(articles = facts.articles, subGoals = subGoals)))
        else if compiled then
          Some(Advance(Goal.Status.Compiled, AdvanceWhy.Compiled(articles = facts.articles, subGoals = subGoals)))
        else if facts.managed == Managed.Managed then Some(Advance(Goal.Status.Seeding, AdvanceWhy.Managed))
        else None
      target.filter(found => rank(found.to) > rank(facts.status))

  private[autopilot] def finished(status: Goal.Status): Boolean =
    status == Goal.Status.Reviewed || status == Goal.Status.Done

  enum Plan derives CanEqual:
    case Needed, Planned

  enum PlanItem derives CanEqual:
    case Added, Missing

  enum Ingest derives CanEqual:
    case Automatic, Manual

  final case class GoalRow(goal: Goal.Slug, status: Goal.Status, plan: Plan) derives CanEqual

  final case class ManagerRow(
      id: Manager.Id,
      kind: ManagerKindDefinition.Kind,
      goal: Option[Goal.Slug],
      state: Manager.State,
      cron: Option[Cron.Text],
      ingest: Option[Ingest],
      planItem: PlanItem,
      extendMinNew: Option[Count]
  ) derives CanEqual

  final case class Settings(
      watchCron: Cron.Text,
      seedCron: Cron.Text,
      finishedWatchCron: Cron.Text,
      watchIngestPerDay: Count,
      extendMinNew: Count
  ) derives CanEqual

  enum Step derives CanEqual:
    case CreateSeed(goal: Goal.Slug, cron: Cron.Text, plan: Plan)
    case CreateWatch(goal: Goal.Slug, cron: Cron.Text, perDay: Count)
    case Resume(id: Manager.Id)
    case SetCron(id: Manager.Id, cron: Cron.Text)
    case AutoIngestOn(id: Manager.Id, perDay: Count)
    case AddPlanItem(id: Manager.Id, goal: Goal.Slug)
    case ExtendMinNew(id: Manager.Id, at: Count)

  def seedKind: ManagerKindDefinition.Kind = ManagerKindDefinition.Kind("seed")
  def watchKind: ManagerKindDefinition.Kind = ManagerKindDefinition.Kind("watch")
  def reviewKind: ManagerKindDefinition.Kind = ManagerKindDefinition.Kind("review")
  def enrichKind: ManagerKindDefinition.Kind = ManagerKindDefinition.Kind("enrich")

  def seedOf(goal: Goal.Slug): Manager.Id = Words.scoped(seedKind, goal)
  def watchOf(goal: Goal.Slug): Manager.Id = Words.scoped(watchKind, goal)
  def review: Manager.Id = Manager.Id("review")
  def enrich: Manager.Id = Manager.Id("enrich")

  def ensure(
      goals: Vector[GoalRow],
      managers: Vector[ManagerRow],
      pausedByAutopilot: Set[Manager.Id],
      settings: Settings
  ): Vector[Step] =
    val byId = managers.map(manager => manager.id -> manager).toMap
    val library = Vector(review, enrich).flatMap(id =>
      byId.get(id).toVector.flatMap { manager =>
        Option.when(manager.state == Manager.State.Paused)(Step.Resume(id)).toVector ++
          Option
            .when(
              id == review && manager.extendMinNew.isEmpty && Count.counted(settings.extendMinNew) > 0
            )(Step.ExtendMinNew(id, settings.extendMinNew))
            .toVector
      }
    )
    def resumed(manager: ManagerRow): Vector[Step] =
      Option
        .when(pausedByAutopilot(manager.id) && manager.state == Manager.State.Paused)(Step.Resume(manager.id))
        .toVector
    val perGoal = goals.sortBy(_.goal)(using Goal.Slug.listed).flatMap { goal =>
      val done = finished(goal.status)
      val seedId = seedOf(goal.goal)
      val seed = byId.get(seedId) match
        case None if done => Vector.empty
        case None         => Vector(Step.CreateSeed(goal.goal, stagger(settings.seedCron, seedId), goal.plan))
        case Some(found)  =>
          resumed(found) ++
            Option.when(!done && found.cron.isEmpty)(Step.SetCron(found.id, stagger(settings.seedCron, found.id))) ++
            Option.when(
              !done && goal.plan == Plan.Needed && found.planItem == PlanItem.Missing &&
                found.state != Manager.State.Stopped
            )(Step.AddPlanItem(found.id, goal.goal))
      val watchCron = if done then settings.finishedWatchCron else settings.watchCron
      val watchId = watchOf(goal.goal)
      val watch = byId.get(watchId) match
        case None        => Vector(Step.CreateWatch(goal.goal, stagger(watchCron, watchId), settings.watchIngestPerDay))
        case Some(found) =>
          resumed(found) ++
            Option.when(found.cron.isEmpty)(Step.SetCron(found.id, stagger(watchCron, found.id))) ++
            Option.when(found.ingest.isEmpty)(Step.AutoIngestOn(found.id, settings.watchIngestPerDay))
      seed ++ watch
    }
    library ++ perGoal

  def applied(managers: Vector[ManagerRow], steps: Vector[Step]): Vector[ManagerRow] =
    steps.foldLeft(managers) { (rows, step) =>
      step match
        case Step.CreateSeed(goal, cron, plan) =>
          rows :+ ManagerRow(
            seedOf(goal),
            seedKind,
            Some(goal),
            Manager.State.Active,
            Some(cron),
            None,
            if plan == Plan.Needed then PlanItem.Added else PlanItem.Missing,
            None
          )
        case Step.CreateWatch(goal, cron, _) =>
          rows :+ ManagerRow(
            watchOf(goal),
            watchKind,
            Some(goal),
            Manager.State.Active,
            Some(cron),
            Some(Ingest.Automatic),
            PlanItem.Missing,
            None
          )
        case Step.Resume(id)          => changed(rows, id)(_.modify(_.state).setTo(Manager.State.Active))
        case Step.SetCron(id, cron)   => changed(rows, id)(_.modify(_.cron).setTo(Some(cron)))
        case Step.AutoIngestOn(id, _) => changed(rows, id)(_.modify(_.ingest).setTo(Some(Ingest.Automatic)))
        case Step.AddPlanItem(id, _)  => changed(rows, id)(_.modify(_.planItem).setTo(PlanItem.Added))
        case Step.ExtendMinNew(id, n) => changed(rows, id)(_.modify(_.extendMinNew).setTo(Some(n)))
    }

  private def changed(rows: Vector[ManagerRow], id: Manager.Id)(
      change: ManagerRow => ManagerRow
  ): Vector[ManagerRow] = rows.map(row => if row.id == id then change(row) else row)

  def toPause(managers: Vector[ManagerRow]): Vector[Manager.Id] =
    managers
      .filter(manager =>
        manager.state == Manager.State.Active && (manager.kind == seedKind || manager.kind == watchKind)
      )
      .map(_.id)

  private[autopilot] def spread(key: Manager.Id): Int = Words.spread(key)

  def stagger(base: Cron.Text, key: Manager.Id): Cron.Text = Words.stagger(base, spread(key))

  enum NextWait derives CanEqual:
    case Off
    case GoalDone
    case NoArticles
    case InProgress(compileOpen: Count, unreviewed: Count)
    case SeedInactive
    case ProposalOpen
    case Cooling(until: At)

  enum Next derives CanEqual:
    case Propose(articles: Count)
    case Wait(why: NextWait)

  final case class NextFacts(
      status: Goal.Status,
      articles: Count,
      unreviewed: Count,
      compileOpen: Count,
      seed: Option[Manager.State],
      proposal: Option[Manager.Item.Status],
      proposalSettled: Option[At]
  ) derives CanEqual

  def inProgress(unreviewed: Count, compileOpen: Count): Option[NextWait] =
    Option.when(Count.counted(unreviewed) > 0 || Count.counted(compileOpen) > 0)(
      NextWait.InProgress(compileOpen = compileOpen, unreviewed = unreviewed)
    )

  def nextArticle(facts: NextFacts, now: At, cooldown: Hours): Next =
    val cooled = facts.proposalSettled.map(settled => At.after(settled, Hours.period(cooldown)))
    if !Hours.set(cooldown) then Next.Wait(NextWait.Off)
    else if facts.status == Goal.Status.Done then Next.Wait(NextWait.GoalDone)
    else if Count.counted(facts.articles) == 0 then Next.Wait(NextWait.NoArticles)
    else
      inProgress(unreviewed = facts.unreviewed, compileOpen = facts.compileOpen)
        .orElse(Option.when(!facts.seed.contains(Manager.State.Active))(NextWait.SeedInactive))
        .orElse(
          Option.when(facts.proposal.exists(status => !Manager.Item.Status.settled(status)))(NextWait.ProposalOpen)
        )
        .orElse(cooled.filter(until => At.later(at = until, than = now)).map(NextWait.Cooling(_)))
        .fold(Next.Propose(facts.articles))(Next.Wait(_))

  def extendDue(newSources: Count, least: Count, lastExtend: Option[At], cooldown: Days, now: At): Option[Count] =
    Option.when(
      Count.counted(least) > 0 && Count.number(newSources) >= Count.number(least) &&
        lastExtend.forall(last => !At.later(at = At.after(last, Days.period(cooldown)), than = now))
    )(newSources)

  def sharedIngestLeft(cap: Count, ingestedToday: Count): Option[Count] =
    Option.when(Count.number(cap) > 0)(Count.of((Count.number(cap) - Count.counted(ingestedToday)).max(0)))

  enum Due derives CanEqual:
    case Now, Later

  def due(last: Option[At], every: Hours, now: At): Due =
    if Hours.set(every) && last.forall(ran => !At.later(at = At.after(ran, Hours.period(every)), than = now)) then
      Due.Now
    else Due.Later

  type Minutes = Minutes.T
  object Minutes extends Newtype[Int, Pure]:
    private[autopilot] def period(minutes: Minutes): Duration = Duration.ofMinutes(unwrap(minutes).max(0).toLong)
    private[autopilot] def set(minutes: Minutes): Boolean = unwrap(minutes) > 0

  def dueEvery(last: Option[At], every: Minutes, now: At): Due =
    if Minutes.set(every) && last.forall(ran => !At.later(at = At.after(ran, Minutes.period(every)), than = now)) then
      Due.Now
    else Due.Later

  def etaDays(open: Count, doneLastWeek: Count): Option[Days] =
    Option.when(Count.number(open) > 0 && Count.number(doneLastWeek) > 0)(
      Days.of(
        ((Count.number(open).toLong * 7L + Count.number(doneLastWeek) - 1L) / Count.number(doneLastWeek)).toInt.max(1)
      )
    )

  type Hour = Hour.T
  object Hour extends Newtype[Int, Pure]:
    private[autopilot] def offset(hour: Hour): Option[Duration] =
      Option.when(unwrap(hour) >= 0)(Duration.ofHours(unwrap(hour).min(23).toLong))

  def digestDue(last: Option[At], hour: Hour, now: At): Due =
    Hour.offset(hour) match
      case None        => Due.Later
      case Some(after) =>
        val day = At.dayStart(now)
        if At.later(at = At.after(day, after), than = now) then Due.Later
        else if last.exists(written => !At.later(at = day, than = written)) then Due.Later
        else Due.Now

  enum GoalPlans derives CanEqual:
    case Offered, Wait

  def goalPlans(unfinished: Count, most: Count): GoalPlans =
    if Count.number(most) > 0 && Count.number(unfinished) > Count.number(most) then GoalPlans.Wait
    else GoalPlans.Offered

  def unfinishedPlanned(goals: Vector[(Goal.Status, Plan)]): Count =
    Count.of(goals.count((status, plan) => plan == Plan.Planned && !finished(status)))

  def openSubGoals(goal: Goal.Slug, childrenOf: Goal.Slug -> Vector[(Goal.Slug, Goal.Status)]): Count =
    @tailrec def walk(pending: List[Goal.Slug], seen: Set[Goal.Slug], open: Int): Int = pending match
      case Nil          => open
      case next :: rest =>
        val fresh = childrenOf(next).filterNot((slug, _) => seen(slug))
        walk(
          fresh.map(_._1).toList ++ rest,
          seen ++ fresh.map(_._1),
          open + fresh.count((_, status) => !finished(status))
        )
    Count.of(walk(List(goal), Set(goal), 0))

  def depth(goal: Goal.Slug, parentOf: Goal.Slug -> Option[Goal.Slug]): Count =
    @tailrec def walk(at: Goal.Slug, seen: Set[Goal.Slug], levels: Int): Int = parentOf(at) match
      case Some(parent) if !seen(parent) && levels < 64 => walk(parent, seen + parent, levels + 1)
      case Some(_) | None                               => levels
    Count.of(walk(goal, Set(goal), 0))

  private object Words extends Newtype[String, Pure]:
    private[AutopilotPolicy] def scoped(kind: ManagerKindDefinition.Kind, goal: Goal.Slug): Manager.Id =
      Manager.Id.lift.carried(carry(s"${text(kind)}:${text(goal).trim}"))
    private[AutopilotPolicy] def spread(key: Manager.Id): Int =
      text(key).foldLeft(17)((hash, char) => 31 * hash + char) & Int.MaxValue
    private[AutopilotPolicy] def stagger(base: Cron.Text, hash: Int): Cron.Text =
      val minute = hash % 60
      val hours = hash / 60
      val hour = hours % 24
      val day = hours / 24
      val written = text(base).trim
      Cron.Text.lift.carried(carry(written.toLowerCase(Locale.ROOT) match
        case "@daily"   => s"$minute $hour * * *"
        case "@weekly"  => s"$minute $hour * * ${day % 7}"
        case "@monthly" => s"$minute $hour ${1 + day % 28} * *"
        case _          => written))
    private def text[A](value: A)(using source: Newtype.Lift[A, String, Pure]): String = unwrap(lift.carried(value))
