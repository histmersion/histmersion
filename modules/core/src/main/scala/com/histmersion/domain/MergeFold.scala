package com.histmersion
package domain
import hearth.kindlings.jsoniterjson.Json

import hearth.kindlings.optics.syntax.*

import com.histmersion.api.exchange.MergeDecision

import com.histmersion.util.data.exchange.{BundleFormat, Diff3}
import com.histmersion.util.text.Fingerprint
import com.histmersion.api.checks.Lint
import com.histmersion.api.automation.Queue
import com.histmersion.api.given

import com.histmersion.domain.automation.Goal
import com.histmersion.api.exchange.Bundle
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.util.json.RawJson.equality
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Direction, "pending G12 (a domain names only lower places)")
@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
@movesTo(FeaturePlace.UtilDataExchange)
object MergeFold:
  type ArticleBody = ArticleBody.T
  object ArticleBody extends Newtype[String, Pure]
  type ConflictCount = ConflictCount.T
  object ConflictCount extends Newtype[Int, Pure]
  type QueueKey = QueueKey.T
  object QueueKey extends Newtype[String, Pure]

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def richer[A](l: A, r: A)(text: A => String): A =
    def score(a: A) =
      val s = text(a)
      (
        Fingerprint.tokens(Fingerprint.TokensS(s)).size,
        s.count(c => c.isLetter && c > 127),
        s.count(_.isUpper),
        s.length
      )
    if summon[Ordering[(Int, Int, Int, Int)]].gt(score(r), score(l)) then r else l

  def union[A](l: List[A], r: List[A], key: A => String): List[A] =
    val seen = l.map(key).toSet
    (l ++ r.filterNot(x => seen(key(x)))).distinctBy(key)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def unionTags[A](l: List[A], r: List[A])(text: A => String): List[A] =
    union(l, r, a => Lint.normaliseTag(Lint.Tag(text(a))).value)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def unionNames[A](l: List[A], r: List[A])(text: A => String): List[A] =
    union(l, r, a => Fingerprint.fold(Fingerprint.FoldS(text(a).trim)).value)

  private def trimmed[A](o: Option[A])(text: A => String): Option[String] = o.map(a => text(a).trim).filter(_.nonEmpty)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def hull(a: Bundle.Range, b: Bundle.Range): Bundle.Range =
    Bundle.Range(
      a.start.zip(b.start).map((x, y) => if x <= y then x else y),
      a.end.zip(b.end).map((x, y) => if x >= y then x else y)
    )

  def overlap(a: Option[Bundle.Range], b: Option[Bundle.Range]): Boolean =
    a.zip(b).forall { (x, y) =>
      x.start.zip(y.end).forall((s, e) => s <= e) && y.start.zip(x.end).forall((s, e) => s <= e)
    }

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def narrower(a: Option[Bundle.Range], b: Option[Bundle.Range]): Option[Bundle.Range] =
    def width(r: Bundle.Range): Long = r.start.zip(r.end).map((s, e) => e.value - s.value).getOrElse(Long.MaxValue)
    (a, b) match
      case (Some(x), Some(y)) => Some(if width(y) < width(x) then y else x)
      case _                  => a.orElse(b)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def foldGoal(
      l: Bundle.Goal,
      r: Bundle.Goal,
      from: MergePlanner.Row.Label,
      planDecision: Option[MergeDecision.Kind] = None
  ): Bundle.Goal =
    def rank(s: Bundle.Goal.Status) = Goal.Status.all.map(_.value).indexOf(s.value)
    val notes = (trimmed(l.notes)(_.value), trimmed(r.notes)(_.value)) match
      case (Some(a), Some(b)) if a == b || a.contains(b) => Some(a)
      case (Some(a), Some(b))                            => Some(s"$a\n\n### From $from\n\n$b")
      case (a, b)                                        => a.orElse(b)
    val (plan, approved) = planOutcome(l, r) match
      case PlanOutcome.Theirs                                                        => (r.plan, r.planApprovedAt)
      case PlanOutcome.Differ if planDecision.contains(MergeDecision.Kind.KeepRight) => (r.plan, r.planApprovedAt)
      case _                                                                         => (l.plan, l.planApprovedAt)
    keepLocalSchedules(
      l.modify(_.status)
        .setTo(if rank(r.status) > rank(l.status) then r.status else l.status)
        .modify(_.notes)
        .setTo(notes.map(Bundle.Goal.Notes(_)))
        .modify(_.tags)
        .setTo(unionTags(l.tags, r.tags)(_.value))
        .modify(_.regions)
        .setTo(unionNames(l.regions, r.regions)(_.value))
        .modify(_.period)
        .setTo(l.period.orElse(r.period))
        .modify(_.parentUid)
        .setTo(l.parentUid.orElse(r.parentUid))
        .modify(_.plan)
        .setTo(plan)
        .modify(_.planApprovedAt)
        .setTo(approved)
        .modify(_.budgetUsd)
        .setTo(l.budgetUsd.orElse(r.budgetUsd))
        .modify(_.rev)
        .setTo(Bundle.Goal.Rev("")),
      r
    )

  enum PlanOutcome derives CanEqual:
    case Ours

    case Theirs

    case Differ

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def planOutcome(l: Bundle.Goal, r: Bundle.Goal): PlanOutcome =
    (l.plan, r.plan) match
      case (_, None)                    => PlanOutcome.Ours
      case (None, Some(_))              => PlanOutcome.Theirs
      case (Some(a), Some(b)) if a == b => PlanOutcome.Ours
      case _                            =>
        (l.planApprovedAt, r.planApprovedAt) match
          case (Some(a), Some(b)) if b > a => PlanOutcome.Theirs
          case (Some(a), Some(b)) if a > b => PlanOutcome.Ours
          case _                           => PlanOutcome.Differ

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def keepLocalSchedules(l: Bundle.Goal, r: Bundle.Goal): Bundle.Goal =
    def key(k: Bundle.GoalLink) = (k.kind, k.target)
    val ls = l.links.getOrElse(Nil)
    val links = (ls ++ r.links.getOrElse(Nil).filterNot(x => ls.exists(y => key(y) == key(x))))
      .sortBy(k => (k.kind.value, k.ref.value, k.refUid.fold("")(_.toString)))
    val ss = l.schedules.getOrElse(Nil)
    val schedules = (ss ++ r.schedules.getOrElse(Nil).filterNot(x => ss.exists(_.kind == x.kind))).sortBy(_.kind.value)
    l.modify(_.links)
      .setTo(Option(links).filter(_.nonEmpty))
      .modify(_.schedules)
      .setTo(Option(schedules).filter(_.nonEmpty))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def scheduleDifferences(
      l: Bundle.Goal,
      r: Bundle.Goal
  ): List[(Bundle.GoalSchedule.Kind, Bundle.GoalSchedule, Bundle.GoalSchedule)] =
    l.schedules
      .getOrElse(Nil)
      .flatMap(a => r.schedules.getOrElse(Nil).find(_.kind == a.kind).filter(_ != a).map(b => (a.kind, a, b)))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def queueKey(t: Bundle.QueueItem.Text): QueueKey =
    QueueKey(Fingerprint.fold(Fingerprint.FoldS(t.value)).value.trim.replaceAll("\\s+", " "))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def foldQueue(l: Bundle.QueueItem, r: Bundle.QueueItem): Bundle.QueueItem =
    val done = l.status.value == Queue.Done || r.status.value == Queue.Done
    l.modify(_.status)
      .setTo(if done then Bundle.QueueItem.Status(Queue.Done) else l.status)
      .modify(_.doneAt)
      .setTo(if l.status.value == Queue.Done then l.doneAt else if done then r.doneAt else l.doneAt)
      .modify(_.topic)
      .setTo(l.topic.orElse(r.topic))
      .modify(_.reason)
      .setTo(l.reason.orElse(r.reason))
      .modify(_.rev)
      .setTo(Bundle.QueueItem.Rev(""))

  enum ArticleOutcome:
    case Same

    case Ours

    case Theirs

    case Merged(body: ArticleOutcome.Merged.Body, baseSha: ArticleOutcome.Merged.BaseSha)

    case Conflict(conflicts: ArticleOutcome.Conflict.Conflicts, baseSha: ArticleOutcome.Conflict.BaseSha)

    case NoBase

  object ArticleOutcome:
    object Merged:
      export MergeFold.ArticleBody as Body
      @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
      type BaseSha = Sha256
      val BaseSha: Sha256.type = Sha256
    object Conflict:
      export MergeFold.ConflictCount as Conflicts
      @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
      type BaseSha = Sha256
      val BaseSha: Sha256.type = Sha256

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def articleOutcome(
      localBody: ArticleBody,
      localHistory: List[(Sha256, ArticleBody)],
      foreignBody: ArticleBody,
      foreignHistory: Set[Sha256]
  ): ArticleOutcome =
    val (ls, fs) = (shaOf(localBody), shaOf(foreignBody))
    if ls == fs then ArticleOutcome.Same
    else if localHistory.exists(_._1 == fs) then ArticleOutcome.Ours
    else if foreignHistory(ls) then ArticleOutcome.Theirs
    else
      localHistory.find((sha, _) => foreignHistory(sha)) match
        case None              => ArticleOutcome.NoBase
        case Some((sha, base)) =>
          val m = Diff3.merge(
            Diff3.Text(base.value),
            Diff3.Text(localBody.value),
            Diff3.Text(foreignBody.value)
          )
          if m.clean then ArticleOutcome.Merged(ArticleBody(m.text.value), sha)
          else ArticleOutcome.Conflict(ConflictCount(m.conflicts.value), sha)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def shaOf(body: ArticleBody): Sha256 =
    Sha256.assume(BundleFormat.sha256Hex(body.value).value)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def foldArticle(l: Bundle.Article, r: Bundle.Article, body: ArticleBody): Bundle.Article =
    l.modify(_.body)
      .setTo(Bundle.Article.Body(body.value))
      .modify(_.summary)
      .setTo(if trimmed(l.summary)(_.value).isDefined then l.summary else r.summary.orElse(l.summary))
      .modify(_.tags)
      .setTo(unionTags(l.tags, r.tags)(_.value))
      .modify(_.regions)
      .setTo(unionNames(l.regions, r.regions)(_.value))
      .modify(_.period)
      .setTo(l.period.orElse(r.period))
      .modify(_.rev)
      .setTo(Bundle.Article.Rev(""))
