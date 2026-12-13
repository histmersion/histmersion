package com.histmersion
package domain.library.acquisition

import domain.library.Citekey
import kernel.Newtype
import util.jobs.Job

import io.github.iltotore.iron.constraint.any.Pure

object Recheck:
  enum Mode derives CanEqual:
    case Apply, DryRun

  enum Scope derives CanEqual:
    case Due, All

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def of[A](values: Vector[A]): Count = carry(values.size)
    def sum(values: Vector[Count]): Count = carry(values.map(unwrap).sum)
    def allowance(perPass: Count, perDay: Count, tried: Count): Count =
      carry(unwrap(perPass).max(0).min((unwrap(perDay) - unwrap(tried)).max(0)))
    def first[A](count: Count, values: Vector[A]): Vector[A] = values.take(unwrap(count).max(0))
    private[acquisition] def many(count: Count): Boolean = unwrap(count) > 1

  final case class Settings(perPass: Count, perDay: Count, kept: Attempt.Kept)
  final case class Asked(mode: Mode, scope: Scope, item: Option[Worklist.Id], limit: Option[Count])
  final case class Held(citekey: Citekey, original: Held.Original)
  object Held:
    enum Original derives CanEqual:
      case Stored, Missing

  enum Action derives CanEqual:
    case NoDoi
    case Close(doi: Work.Doi, citekey: Citekey)
    case Fetch(doi: Work.Doi, into: Option[Citekey])

  final case class Fact(item: Worklist.Item, action: Action, attempts: Vector[Attempt]):
    def verdict(generation: Attempt.Generation, settings: Verdict.Settings, now: Worklist.Time): Verdict =
      action match
        case Action.NoDoi       => Verdict.NoIdentifier
        case Action.Close(_, _) => Verdict.Converting(None)
        case Action.Fetch(_, _) => Verdict.of(Verdict.Identifier.Named, attempts, generation, settings, now)

    private[acquisition] def due(
        generation: Attempt.Generation,
        settings: Verdict.Settings,
        now: Worklist.Time
    ): Boolean =
      attempts.headOption.filter(_.generation == generation).forall { last =>
        val after = if last.failed then settings.retry else settings.every
        Worklist.Time.due(Worklist.Time.plus(last.attemptedAt, after), now)
      }

  final case class Plan(
      open: Count,
      withDoi: Count,
      due: Count,
      allowance: Count,
      closing: Vector[Fact],
      trying: Vector[Fact],
      unidentified: Vector[Fact]
  )
  final case class Report(
      mode: Mode,
      plan: Plan,
      closed: Count,
      fetched: Count,
      noCopy: Count,
      failed: Count,
      rows: Vector[Row],
      job: Option[Job]
  )

  def action(text: Worklist.Text, held: Map[Work.Doi, Held]): Action =
    Work.Doi.within(Work.Written.lift.carried(text)).headOption match
      case None      => Action.NoDoi
      case Some(doi) =>
        held.get(doi) match
          case Some(Held(citekey, Held.Original.Stored)) => Action.Close(doi, citekey)
          case other                                     => Action.Fetch(doi, other.map(_.citekey))

  def plan(
      facts: Vector[Fact],
      asked: Asked,
      generation: Attempt.Generation,
      verdicts: Verdict.Settings,
      settings: Settings,
      tried: Count,
      now: Worklist.Time
  ): Plan =
    val selected = facts.filter(fact => asked.item.forall(_ == fact.item.id))
    val closing = selected.filter(_.action match
      case Action.Close(_, _)                => true
      case Action.NoDoi | Action.Fetch(_, _) => false)
    val fetchable = selected
      .filter(_.action match
        case Action.Fetch(_, _)                => true
        case Action.NoDoi | Action.Close(_, _) => false)
      .sortBy(fact => (fact.attempts.headOption.map(_.attemptedAt), fact.item.id))
    val due =
      fetchable.filter(fact => asked.item.isDefined || asked.scope == Scope.All || fact.due(generation, verdicts, now))
    val allowance = if asked.item.isDefined then Count(1)
    else if asked.scope == Scope.All then Count.of(due)
    else Count.allowance(perPass = asked.limit.getOrElse(settings.perPass), perDay = settings.perDay, tried = tried)
    Plan(
      open = Count.of(selected),
      withDoi = Count.of(closing ++ fetchable),
      due = Count.of(due),
      allowance = allowance,
      closing = closing,
      trying = Count.first(allowance, due),
      unidentified = selected.filter(_.action == Action.NoDoi)
    )

  def triedToday(attempts: Vector[Attempt], now: Worklist.Time): Count =
    val start = Worklist.Time.dayStart(now)
    Count.of(
      attempts.filter(attempt =>
        Worklist.Time.due(start, attempt.attemptedAt) && (attempt.outcome match
          case Attempt.Outcome.Fetched(_) | Attempt.Outcome.NoCopy | Attempt.Outcome.Failed(_) => true
          case Attempt.Outcome.Closed(_) | Attempt.Outcome.Legacy(_, _)                        => false)
      )
    )

  enum Result derives CanEqual:
    case Closed, Fetched, NoCopy, Failed

  final case class Row(
      item: Worklist.Id,
      doi: Option[Work.Doi],
      action: Row.Action,
      detail: Row.Detail,
      citekey: Option[Citekey]
  )
  object Row:
    type Action = Action.T
    object Action extends Newtype[String, Pure]
    type Detail = Detail.T
    object Detail extends Newtype[String, Pure]

  def preview(fact: Fact): Row = fact.action match
    case Action.Close(doi, citekey) =>
      Row(
        fact.item.id,
        Some(doi),
        Row.Action("would-close"),
        Row.Detail("in the corpus with its original"),
        Some(citekey)
      )
    case Action.Fetch(doi, into) =>
      Row(
        fact.item.id,
        Some(doi),
        Row.Action("would-try"),
        if fact.attempts.isEmpty then Row.Detail("never checked") else Row.Detail("due under the current providers"),
        into
      )
    case Action.NoDoi => Row(fact.item.id, None, Row.Action("no-doi"), Row.Detail("no DOI in its text"), None)
