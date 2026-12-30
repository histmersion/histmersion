package com.histmersion
package domain.automation.data

import domain.automation.goals.StoredGoal
import domain.automation.subjects.{Goal, Subject}
import domain.automation.worklists.QueueItem
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.Newtype
import util.data.exchange.{
  Bundle,
  BundlePlan,
  Diff3,
  Kind,
  MergePlanner,
  PairQuestions,
  PlanFolds,
  PlanMerge,
  PlanQuestions,
  PlanRelabels,
  PlanRun,
  SourcePair
}
import util.data.registry.Contribution
import util.identity.{Origin, Record}

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

final case class AutomationPlan(
    goals: AutomationPlan.Sides[AutomationPlan.GoalRow],
    queue: AutomationPlan.Sides[AutomationPlan.QueueRow],
    aliases: AutomationPlan.Sides[StoredGoal.Alias],
    encoding: AutomationPlan.Encoding,
    mapping: Map[Id[Record], Id[Record]] = Map.empty,
    names: Map[Id[Record], PlanRelabels.Label] = Map.empty,
    unkept: Vector[PlanQuestions.Text] = Vector.empty
) extends PlanRun:
  import AutomationPlan.*
  import BundlePlan.Decision
  import PlanQuestions.Alternative as Alt

  def owner: Contribution.Owner = AutomationProtocol.contribution.owner
  def foreign: Vector[BundlePlan.Line] = goals.right.map(_.line) ++ queue.right.map(_.line)
  def local: Vector[BundlePlan.Line] = goals.left.map(_.line) ++ queue.left.map(_.line)
  override def identities: Set[Id[Record]] =
    goals.right.flatMap(_.links.flatMap(_.uid)).toSet ++ aliases.right.map(_.goalUid)
  def labels: Map[Kind, Set[PlanRelabels.Label]] = Map(
    Kind.Goal -> ((goals.left ++ goals.right).map(_.line.label) ++ aliases.left.map(value =>
      PlanRelabels.Label.lift.carried(value.alias)
    )).toSet
  )
  def bodies: Map[Bundle.Digest, Diff3.Text] = Map.empty
  def matches(input: MergePlanner.Input): Vector[SourcePair] = Vector.empty
  def sourceQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = Vector.empty
  def first(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] =
    Right(PlanRun.Changed(this.modify(_.unkept).setTo(Vector.empty), PlanMerge.empty.modify(_.notes).setTo(unkept)))
  def relinked(citekeys: Map[PlanRelabels.Label, PlanRelabels.Label]): Either[Problems, PlanRun] = Right(this)

  private def goalPairs(context: PairQuestions): Vector[(GoalRow, GoalRow)] = goals.right.flatMap { right =>
    context.rows.find(_.line.foreign == right.line.foreign).flatMap { row =>
      goals.left.find(_.line.uid == right.line.uid) match
        case Some(left) if row.decision == Decision.Conflict                                 => Some(right -> left)
        case Some(_)                                                                         => None
        case None if row.decision == Decision.Insert || row.decision == Decision.FastForward =>
          val owner = goals.left
            .find(_.value.goal.slug == right.value.goal.slug)
            .orElse(
              aliases.left
                .find(_.alias == right.value.goal.slug)
                .flatMap(alias => goals.left.find(_.line.uid == alias.goalUid))
            )
          owner.filterNot(value => context.input.tombstoned(value.line.uid)).map(right -> _)
        case None => None
    }
  }

  private def queuePairs(context: PairQuestions): Vector[(QueueRow, QueueRow)] =
    val occupied = queue.right.map(_.line.uid).toSet.intersect(queue.left.map(_.line.uid).toSet)
    val same = queue.right.flatMap(right =>
      Option
        .when(context.rows.exists(row => row.line.foreign == right.line.foreign && row.decision == Decision.Conflict))(
          queue.left.find(_.line.uid == right.line.uid).map(right -> _)
        )
        .flatten
    )
    queue.right.sortWith((one, other) => one.line.foreign.precedes(other.line.foreign)).foldLeft(same) {
      (found, right) =>
        val writable = context.rows.exists(row =>
          row.line.foreign == right.line.foreign &&
            (row.decision == Decision.Insert || row.decision == Decision.FastForward)
        )
        if !writable || occupied(right.line.uid) then found
        else
          val candidates = queue.left.filterNot(left =>
            occupied(left.line.uid) || found.exists(_._2.line.uid == left.line.uid) || context.input
              .tombstoned(left.line.uid)
          )
          QueueItem
            .matching(right.value, candidates.map(_.value))
            .flatMap(value => candidates.find(_.line.uid == value.mark.uid))
            .fold(found)(left => found :+ (right -> left))
    }

  private def planId(right: GoalRow, left: GoalRow): PlanQuestions.Id = PlanQuestions.Id.of(
    PlanQuestions.Kind.GoalPlanDiffers,
    Kind.Goal,
    right = Vector(right.line.foreign),
    left = Vector(left.line.uid),
    rightRev = right.line.foreignRev,
    leftRev = left.line.rev,
    PlanQuestions.Text("")
  )
  def ownedQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = goalPairs(context).collect {
    case (right, left)
        if StoredGoal.planOutcome(local = left.value, incoming = right.value) == StoredGoal.PlanOutcome.Different =>
      PlanQuestions.Issue(
        planId(right = right, left = left),
        PlanQuestions.Kind.GoalPlanDiffers,
        Kind.Goal,
        PlanQuestions.Severity.Blocking,
        Text.planTitle(left.value.goal.slug),
        left = Some(PlanQuestions.Side(left.line.uid, left.line.label, encoding.approved(left.value))),
        right = Some(PlanQuestions.Side(right.line.foreign, right.line.label, encoding.approved(right.value))),
        Vector(PlanQuestions.Text("the plan approved later wins when both say when; here they do not")),
        Vector(Alt.KeepLeft, Alt.KeepRight),
        None,
        None,
        Some(PlanQuestions.Detail(fields = encoding.plans(left = left.value, right = right.value), text = None)),
        Set.empty
      )
  }
  override def rowQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] =
    val handled = (goalPairs(context).map(_._1.line.foreign) ++ queuePairs(context).map(_._1.line.foreign)).toSet
    super.rowQuestions(context).filterNot(_.right.exists(side => handled(side.uid)))

  private def localizedGoal(
      row: GoalRow,
      mapped: Map[Id[Record], Id[Record]],
      labels: Map[Id[Record], PlanRelabels.Label]
  ): Either[Problems, GoalRow] =
    def uid(value: Id[Record]): Id[Record] = mapped.getOrElse(value, value)
    val nextUid = uid(row.line.uid)
    val linked = row.links.map(link =>
      val target = link.uid.map(uid)
      val ref = target.fold(link.value.ref)(value =>
        if link.value.kind == Goal.Link.Kind.QueueItem then Text.subject(value)
        else labels.get(value).fold(link.value.ref)(Subject.lift.carried(_))
      )
      link.modify(_.uid).setTo(target).modify(_.value.ref).setTo(ref)
    )
    val value = row.value
      .modify(_.mark.uid)
      .setTo(nextUid)
      .modify(_.goal.slug)
      .using(slug =>
        Option.when(nextUid != row.line.uid)(nextUid).flatMap(labels.get).fold(slug)(Goal.Slug.lift.carried(_))
      )
      .modify(_.parentUid)
      .using(_.map(uid))
      .modify(_.links)
      .setTo(linked.map(_.value))
    encoding.goal(value, linked, row.line)

  def localized(
      mapped: Map[Id[Record], Id[Record]],
      labels: Map[Id[Record], PlanRelabels.Label]
  ): Either[Problems, PlanRun] =
    for
      nextGoals <- goals.right.foldLeft[Either[Problems, Vector[GoalRow]]](Right(Vector.empty)) { (done, row) =>
        for
          found <- done
          next <- localizedGoal(row, mapped, labels)
        yield found :+ next
      }
      nextQueue <- queue.right.foldLeft[Either[Problems, Vector[QueueRow]]](Right(Vector.empty)) { (done, row) =>
        for
          found <- done
          next <-
            if mapped.contains(row.value.mark.uid) then
              encoding.queued(row.value.modify(_.mark.uid).using(uid => mapped.getOrElse(uid, uid)), row.line)
            else Right(row)
        yield found :+ next
      }
    yield this
      .modify(_.goals.right)
      .setTo(nextGoals)
      .modify(_.queue.right)
      .setTo(nextQueue)
      .modify(_.aliases.right)
      .using(_.map(alias => alias.modify(_.goalUid).using(uid => mapped.getOrElse(uid, uid))))
      .modify(_.mapping)
      .setTo(
        (mapping.keySet ++ mapped.keySet)
          .map(key => key -> mapped.getOrElse(mapping.getOrElse(key, key), mapping.getOrElse(key, key)))
          .toMap
      )
      .modify(_.names)
      .setTo(names.map((uid, name) => mapped.getOrElse(uid, uid) -> name) ++ labels)

  private def joined(left: Vector[Link], right: Vector[Link]): Vector[Link] =
    def same(one: Link, other: Link): Boolean = one.value.kind == other.value.kind &&
      (if one.uid.nonEmpty || other.uid.nonEmpty then one.uid == other.uid else one.value.ref == other.value.ref)
    (left ++ right.filterNot(value => left.exists(previous => same(one = previous, other = value)))).sortWith {
      (one, other) =>
        val kind = Goal.Slug.listed
          .compare(Goal.Slug.lift.carried(one.value.kind.wire), Goal.Slug.lift.carried(other.value.kind.wire))
        val ref =
          Goal.Slug.listed.compare(Goal.Slug.lift.carried(one.value.ref), Goal.Slug.lift.carried(other.value.ref))
        if kind != 0 then kind < 0
        else if ref != 0 then ref < 0
        else
          (one.uid, other.uid) match
            case (None, Some(_))    => true
            case (Some(a), Some(b)) => a.precedes(b)
            case _                  => false
    }

  def merged(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] =
    val pairs = goalPairs(context)
    val queues = queuePairs(context)
    val folds = (pairs.map((right, left) => right.line.uid -> left.line.uid) ++ queues.map((right, left) =>
      right.line.uid -> left.line.uid
    )).toMap
    val mapped = mapping.map((from, to) => from -> folds.getOrElse(to, to)) ++ folds
    val labels = names ++ pairs.map((_, left) => left.line.uid -> left.line.label)
    val folded = pairs.foldLeft[Either[Problems, (Vector[GoalRow], PlanMerge)]](Right(goals.right -> PlanMerge.empty)) {
      (done, pair) =>
        val (right, left) = pair
        for
          previous <- done
          local <- localizedGoal(left, mapped, labels)
          incoming <- localizedGoal(right, mapped, labels)
          choice =
            if answers.decision(planId(right = right, left = left)).exists(_.kind == Alt.KeepRight) then
              StoredGoal.PlanChoice.Incoming
            else StoredGoal.PlanChoice.Local
          links = joined(left = local.links, right = incoming.links)
          value = StoredGoal
            .folded(local = local.value, incoming = incoming.value, Text.from(context.input.manifest.instance), choice)
            .modify(_.links)
            .setTo(links.map(_.value))
          next <- encoding.goal(value, links, right.line)
          changed = PlanMerge.empty
            .modify(_.requirements)
            .setTo(Vector(PlanMerge.Requirement.Merge(right.line.foreign)))
            .modify(_.effects.tally)
            .setTo(Vector(PlanMerge.Count.GoalsMerged))
            .modify(_.effects.touch)
            .setTo(Set(left.line.uid))
            .modify(_.overrides)
            .setTo(Map(right.line.foreign -> (if next.line.rev == left.line.rev then Decision.Unchanged
                                              else Decision.FastForward)))
            .modify(_.folds)
            .setTo(
              Option
                .when(right.line.uid != left.line.uid)(PlanFolds.Fold(from = right.line.foreign, to = left.line.uid))
                .toVector
            )
            .modify(_.replacements)
            .setTo(Vector(next.line))
            .modify(_.information)
            .setTo(Vector(Text.goalFolded(left.value.goal.slug)))
        yield previous._1.map(row => if row.line.foreign == right.line.foreign then next else row) -> previous._2
          .followedBy(changed)
    }
    for
      withGoals <- folded
      withQueue <- queues
        .foldLeft[Either[Problems, (Vector[QueueRow], PlanMerge)]](Right(queue.right -> withGoals._2)) { (done, pair) =>
          val (right, left) = pair
          for
            previous <- done
            next <- encoding.queued(QueueItem.folded(local = left.value, incoming = right.value), right.line)
            changed = PlanMerge.empty
              .modify(_.requirements)
              .setTo(Vector(PlanMerge.Requirement.Merge(right.line.foreign)))
              .modify(_.effects.tally)
              .setTo(Vector(PlanMerge.Count.QueueMerged))
              .modify(_.effects.touch)
              .setTo(Set(left.line.uid))
              .modify(_.overrides)
              .setTo(Map(right.line.foreign -> (if next.line.rev == left.line.rev then Decision.Unchanged
                                                else Decision.FastForward)))
              .modify(_.folds)
              .setTo(
                Option
                  .when(right.line.uid != left.line.uid)(PlanFolds.Fold(from = right.line.foreign, to = left.line.uid))
                  .toVector
              )
              .modify(_.replacements)
              .setTo(Vector(next.line))
              .modify(_.information)
              .setTo(Vector(Text.queueFolded(left.value.text)))
          yield previous._1.map(row => if row.line.foreign == right.line.foreign then next else row) -> previous._2
            .followedBy(changed)
        }
      retained <- withGoals._1.foldLeft[Either[Problems, Vector[GoalRow]]](Right(Vector.empty)) { (done, right) =>
        for
          found <- done
          next <- goals.left
            .find(_.line.uid == right.line.uid)
            .filterNot(left => pairs.exists(_._2.line.uid == left.line.uid)) match
            case None       => Right(right)
            case Some(left) =>
              for
                local <- localizedGoal(left, mapped, labels)
                incoming <- localizedGoal(right, mapped, labels)
                links = joined(left = local.links, right = incoming.links)
                schedules = local.value.schedules ++ right.value.schedules.filterNot(row =>
                  local.value.schedules.exists(_.kind == row.kind)
                )
                result <- encoding.goal(
                  right.value.modify(_.links).setTo(links.map(_.value)).modify(_.schedules).setTo(schedules),
                  links,
                  right.line
                )
              yield result
        yield found :+ next
      }
    yield
      val scheduleInfo = goals.right.flatMap { right =>
        pairs
          .find(_._1.line.foreign == right.line.foreign)
          .map(_._2)
          .orElse(goals.left.find(_.line.uid == right.line.uid))
          .toVector
          .flatMap { left =>
            left.value.schedules.flatMap(a =>
              right.value.schedules
                .find(b =>
                  b.kind == a.kind && (b.cron != a.cron || b.enabled != a.enabled || b.budgetUsd != a.budgetUsd)
                )
                .map(b => Text.schedule(left.value.goal.slug, local = a, incoming = b))
            )
          }
      }
      val localizedAliases = aliases.right.map(alias => alias.modify(_.goalUid).using(uid => folds.getOrElse(uid, uid)))
      val omitted = localizedAliases.filter(alias =>
        goals.left
          .find(_.value.goal.slug == alias.alias)
          .map(_.line.uid)
          .orElse(aliases.left.find(_.alias == alias.alias).map(_.goalUid))
          .exists(uid => uid != alias.goalUid && !context.input.tombstoned(uid))
      )
      val next = this
        .modify(_.goals.right)
        .setTo(retained)
        .modify(_.queue.right)
        .setTo(withQueue._1)
        .modify(_.aliases.right)
        .setTo(localizedAliases.filterNot(omitted.contains))
      val replacements =
        retained.map(_.line).filter(line => goals.right.find(_.line.foreign == line.foreign).exists(_.line != line))
      PlanRun.Changed(
        next,
        withQueue._2
          .modify(_.replacements)
          .using(old => old.filterNot(line => replacements.exists(_.foreign == line.foreign)) ++ replacements)
          .modify(_.information)
          .using(scheduleInfo ++ _)
          .modify(_.notes)
          .using(_ ++ omitted.map(value => Text.omitted(value.alias)))
      )

  override def projected: Either[Problems, Vector[PlanMerge.Entry]] =
    aliases.right.foldLeft[Either[Problems, Vector[PlanMerge.Entry]]](Right(Vector.empty)) { (done, alias) =>
      for
        found <- done
        next <- encoding.alias(alias)
      yield found :+ next
    }

object AutomationPlan:
  final case class Sides[A](right: Vector[A], left: Vector[A])
  final case class Link(value: StoredGoal.Link, uid: Option[Id[Record]])
  final case class GoalRow(value: StoredGoal, links: Vector[Link], line: BundlePlan.Line)
  final case class QueueRow(value: QueueItem, line: BundlePlan.Line)
  trait Encoding:
    def goal(value: StoredGoal, links: Vector[Link], template: BundlePlan.Line): Either[Problems, GoalRow]
    def queued(value: QueueItem, template: BundlePlan.Line): Either[Problems, QueueRow]
    def alias(value: StoredGoal.Alias): Either[Problems, PlanMerge.Entry]
    def approved(value: StoredGoal): Vector[PlanQuestions.Text]
    def plans(left: StoredGoal, right: StoredGoal): Vector[PlanQuestions.Field]
  private object Text extends Newtype[String, Pure]:
    def from(instance: Bundle.Instance): Origin.Label =
      instance.label
        .map(value => unwrap(lift.carried(value)).trim)
        .filter(_.nonEmpty)
        .map(value => Origin.Label.lift.carried(carry(value)))
        .getOrElse(Origin.Label.lift.carried(carry(instance.id.toString.take(8))))
    def subject(uid: Id[Record]): Subject = Subject.lift.carried(carry(uid.toString))
    def planTitle(slug: Goal.Slug): PlanQuestions.Text = PlanQuestions.Text.lift.carried(
      carry(s"goal ${unwrap(lift.carried(slug))}: two different approved plans, and neither is known to be the newer")
    )
    def goalFolded(slug: Goal.Slug): PlanQuestions.Text = PlanQuestions.Text.lift.carried(
      carry(s"goal ${unwrap(lift.carried(slug))}: the same goal on both sides — the status further along, notes joined")
    )
    def queueFolded(text: QueueItem.Text): PlanQuestions.Text =
      val all = unwrap(lift.carried(text)).take(60).replaceAll("\\s+", " ").trim
      val clipped = if all.length <= 50 then all else all.take(49) + "…"
      PlanQuestions.Text.lift.carried(
        carry(s"queue item «$clipped»: the same item on both sides — one item, done if done anywhere")
      )
    def schedule(slug: Goal.Slug, local: StoredGoal.Schedule, incoming: StoredGoal.Schedule): PlanQuestions.Text =
      PlanQuestions.Text.lift.carried(
        carry(
          s"goal ${unwrap(lift.carried(slug))}: its ${unwrap(lift.carried(local.kind))} schedule differs (here ${unwrap(
              lift.carried(local.cron)
            )}${if local.enabled == StoredGoal.Enabled(literal = false) then " off" else ""}, the bundle's ${unwrap(
              lift.carried(incoming.cron)
            )}${
              if incoming.enabled == StoredGoal.Enabled(literal = false) then " off" else ""
            }) — this collection's is kept"
        )
      )
    def omitted(slug: Goal.Slug): PlanQuestions.Text = PlanQuestions.Text.lift.carried(
      carry(s"old goal slug ${unwrap(lift.carried(slug))}: names another goal here — the bundle's is left out")
    )
