package com.histmersion
package api.library.acquisition

import api.kernel.contribution.PluginStanding
import api.kernel.problem.Problem
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown
import util.nonempty.NonEmptyVector

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

object Research:
  type Who = Who.T
  object Who extends Newtype[String, Pure]
  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]
  type Generation = Generation.T
  object Generation extends Newtype[String, Pure]
  type Provider = Provider.T
  object Provider extends Newtype[String, Pure]
  type Url = Url.T
  object Url extends Newtype[String, Pure]
  type Licence = Licence.T
  object Licence extends Newtype[String, Pure]
  type ApprovalId = ApprovalId.T
  object ApprovalId extends Newtype[Long, Pure]
  enum Actor derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    case Owner, Agents

  final case class Totals(owner: Candidate.Count, agents: Candidate.Count)
      derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class State(totals: Totals, items: Vector[Item], at: Worklist.At)
      derives KindlingsJsonValueCodec,
        KindlingsSchema:
    def taking(step: Step): Vector[Item] = items.filter(_.step.contains(step))

    def due(when: When): Vector[Item] =
      items.filter(item => item.who == Actor.Agents && When.of(item.next, at) == when)

    def steps: Vector[Step] = Step.values.toVector.filter(step => taking(step).nonEmpty)

    def whens: Vector[When] = When.values.toVector.filter(when => due(when).nonEmpty)

  enum Step derives CanEqual:
    case Decide, DownloadInBrowser, Borrow, BuyOrBorrow, AddIdentifier, LookAtStuckProvider, ResumeRun, DoTask

  enum When derives CanEqual:
    case Now, Today, Later

  object When:
    def of(next: Option[Worklist.At], now: Worklist.At): When = next match
      case None                                                                => Now
      case Some(at) if Ordering[Worklist.At].lteq(at, now)                     => Now
      case Some(at) if Ordering[Worklist.At].lt(at, Worklist.At.dayAfter(now)) => Today
      case Some(_)                                                             => Later

  enum Item derives KindlingsJsonValueCodec, KindlingsSchema:
    case Decision(approval: Approval, actor: Actor)
    case Acquisition(
        item: Worklist.Id,
        text: Worklist.Text,
        verdict: Verdict,
        last: Option[Worklist.At],
        tries: Worklist.Tries,
        creator: Option[Worklist.Creation],
        goal: Option[Worklist.Goal]
    )
    case Task(
        item: Worklist.Id,
        text: Worklist.Text,
        actor: Actor,
        creator: Option[Worklist.Creation],
        goal: Option[Worklist.Goal]
    )
    case PausedRun(
        run: Worklist.Job,
        pipeline: Worklist.Label,
        cause: Option[Problem],
        resumes: Option[Worklist.At],
        actor: Actor
    )

    def who: Actor = this match
      case Decision(_, actor)                     => actor
      case Acquisition(_, _, verdict, _, _, _, _) => verdict.who
      case Task(_, _, actor, _, _)                => actor
      case PausedRun(_, _, _, _, actor)           => actor

    def step: Option[Step] =
      if who != Actor.Owner then None
      else
        this match
          case Decision(_, _)                         => Some(Step.Decide)
          case Acquisition(_, _, verdict, _, _, _, _) => verdict.step
          case Task(_, _, _, _, _)                    => Some(Step.DoTask)
          case PausedRun(_, _, _, _, _)               => Some(Step.ResumeRun)

    def next: Option[Worklist.At] = this match
      case Acquisition(_, _, verdict, _, _, _, _) => verdict.nextCheck
      case PausedRun(_, _, _, resumes, _)         => resumes
      case Decision(_, _) | Task(_, _, _, _, _)   => None

  final case class Approval(
      id: ApprovalId,
      runId: Option[Worklist.Job],
      kind: Kind,
      citekey: Worklist.Label,
      status: Option[Worklist.Label],
      current: Option[Worklist.Label],
      edgeKind: Option[Worklist.Label],
      target: Option[Worklist.Label],
      evidence: Worklist.Text,
      quote: Option[Worklist.Text],
      state: Worklist.Status,
      note: Option[Worklist.Text],
      result: Option[Worklist.Text],
      createdAt: Worklist.At,
      decidedAt: Option[Worklist.At],
      subject: Option[Worklist.Label],
      plan: Option[Plan],
      article: Option[Draft],
      filter: Option[FilterProposal],
      articles: Option[ArticlePlan],
      hintEffect: Option[Hint],
      creator: Option[Worklist.Creation]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Plan(
      goal: Worklist.Goal,
      rationale: Worklist.Text,
      subGoals: Vector[SubGoal],
      queries: Vector[Worklist.Text],
      works: Vector[Work],
      dropped: Vector[Worklist.Text]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class SubGoal(
      slug: Worklist.Goal,
      title: Worklist.Text,
      notes: Option[Worklist.Text],
      tags: Vector[Worklist.Label]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Work(
      doi: Candidate.Doi,
      title: Option[Candidate.Title],
      year: Option[Candidate.Count],
      authors: Vector[Candidate.Author],
      citekey: Option[Worklist.Label],
      inCorpus: Candidate.OpenAccess,
      isOa: Candidate.OpenAccess,
      why: Worklist.Text
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Selection(
      query: Option[Worklist.Text],
      topics: Vector[Worklist.Label],
      tags: Vector[Worklist.Label],
      status: Vector[Worklist.Label],
      places: Vector[Worklist.Label],
      authors: Vector[Worklist.Label],
      from: Option[Candidate.Count],
      to: Option[Candidate.Count],
      extraQueries: Vector[Worklist.Text]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class FilterProposal(
      slug: Worklist.Label,
      filter: Selection,
      rationale: Worklist.Text,
      total: Candidate.Count,
      cited: Candidate.Count,
      citedIn: Candidate.Count,
      missed: Vector[Worklist.Label],
      sample: Vector[Worklist.Label]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class ProposedArticle(
      slug: Worklist.Label,
      title: Worklist.Text,
      kind: Worklist.Label,
      filter: Selection,
      why: Worklist.Text,
      hits: Candidate.Count,
      overlap: Ratio,
      overlapWith: Option[Worklist.Label]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
  type Ratio = Ratio.T
  object Ratio extends Newtype[Double, Pure]
  final case class ArticlePlan(
      goal: Worklist.Goal,
      rationale: Worklist.Text,
      articles: Vector[ProposedArticle],
      dropped: Vector[Problem]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Reason(citekey: Worklist.Label, reason: Worklist.Text)
      derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Draft(
      slug: Worklist.Label,
      mode: Worklist.Label,
      title: Worklist.Text,
      kind: Worklist.Label,
      text: Worklist.Text,
      summary: Option[Worklist.Text],
      section: Option[Worklist.Text],
      cited: Vector[Worklist.Label],
      notUsed: Vector[Worklist.Label],
      problems: Vector[Worklist.Text],
      filter: Worklist.Text,
      reasons: Vector[Reason]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Hint(
      managerId: Worklist.Label,
      hint: ApprovalId,
      text: Worklist.Text,
      effect: Effect,
      by: Worklist.Label,
      why: Worklist.Text
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Effect(
      action: Worklist.Label,
      targets: Vector[Worklist.Label],
      tag: Option[Worklist.Label],
      topic: Option[Worklist.Label],
      goal: Option[Worklist.Goal],
      until: Option[Worklist.Label],
      untilSource: Option[Worklist.Label],
      priority: Option[Candidate.Count],
      config: Option[Configuration]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Model(role: Worklist.Label, model: Worklist.Label) derives KindlingsJsonValueCodec, KindlingsSchema
  final case class Configuration(
      maxRuns: Option[Candidate.Count],
      maxOpen: Option[Candidate.Count],
      rounds: Option[Candidate.Count],
      maxRunsPerArticle: Option[Candidate.Count],
      noProgressRuns: Option[Candidate.Count],
      reopenLimit: Option[Candidate.Count],
      cooldownMinutes: Option[Candidate.Count],
      lowWater: Option[Candidate.Count],
      refillBatch: Option[Candidate.Count],
      maxFailures: Option[Candidate.Count],
      budgetUsd: Option[Ratio],
      includeTags: Option[Vector[Worklist.Label]],
      includeGoal: Option[Worklist.Goal],
      models: Option[Vector[Model]],
      staleAfterDays: Option[Candidate.Count],
      inferFilter: Option[Candidate.OpenAccess],
      minSources: Option[Candidate.Count],
      maxArticles: Option[Candidate.Count],
      sweeps: Option[Vector[Worklist.Label]],
      autoIngest: Option[Candidate.OpenAccess],
      autoIngestPerDay: Option[Candidate.Count],
      dailyUsd: Option[Ratio],
      autoApprove: Option[Candidate.OpenAccess],
      extendMinNew: Option[Candidate.Count]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  enum Verdict derives KindlingsJsonValueCodec, KindlingsSchema:
    case Unchecked(due: Worklist.At)
    case Converting(source: Option[Provider])
    case Retrying(failures: Candidate.Count, next: Worklist.At, last: Vector[Problem])
    case Stuck(failures: Candidate.Count, since: Worklist.At, last: Vector[Problem])
    case ManualDownload(url: Option[Url])
    case Borrow
    case NoFreeCopy(recheck: Worklist.At)
    case NoIdentifier

    def who: Actor = this match
      case Unchecked(_) | Converting(_) | Retrying(_, _, _)                           => Actor.Agents
      case Stuck(_, _, _) | ManualDownload(_) | Borrow | NoFreeCopy(_) | NoIdentifier => Actor.Owner

    def step: Option[Step] = this match
      case Unchecked(_) | Converting(_) | Retrying(_, _, _) => None
      case Stuck(_, _, _)                                   => Some(Step.LookAtStuckProvider)
      case ManualDownload(_)                                => Some(Step.DownloadInBrowser)
      case Borrow                                           => Some(Step.Borrow)
      case NoFreeCopy(_)                                    => Some(Step.BuyOrBorrow)
      case NoIdentifier                                     => Some(Step.AddIdentifier)

    def nextCheck: Option[Worklist.At] = this match
      case Unchecked(due)                                                             => Some(due)
      case Retrying(_, next, _)                                                       => Some(next)
      case NoFreeCopy(recheck)                                                        => Some(recheck)
      case Converting(_) | Stuck(_, _, _) | ManualDownload(_) | Borrow | NoIdentifier => None

  final case class History(item: Worklist.Id, text: Worklist.Text, verdict: Verdict, attempts: Vector[Attempt])
      derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Attempt(
      at: Worklist.At,
      trigger: Trigger,
      generation: Generation,
      outcome: Outcome,
      answers: Vector[Answer],
      oa: Option[Oa]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
  enum Outcome derives KindlingsJsonValueCodec, KindlingsSchema:
    case Closed(citekey: Worklist.Label)
    case Fetched(source: Provider)
    case NoCopy
    case Failed(why: NonEmptyVector[Problem])
    case OldCheck(note: Option[Worklist.Reason], checks: Worklist.Tries)
    case Unreadable(trigger: Word, outcome: Word, why: NonEmptyVector[Problem])
  object Outcome:
    private[acquisition] def unreadable(found: Outcome.Unreadable): String =
      s"unreadable: trigger '${found.trigger.shown}', outcome '${found.outcome.shown}' — " +
        found.why.toVector.map(_.text.shown).mkString("; ")
  enum Trigger derives KindlingsJsonValueCodec, KindlingsSchema:
    case PersonIngest, WatcherBacklog, Recheck, OldCheck, Unreadable
  type Word = Word.T
  object Word extends Newtype[String, Pure]
  enum Said derives KindlingsJsonValueCodec, KindlingsSchema:
    case NoIdentifier, NotHeld, Unanswered, RateLimited, Unconfigured, BotChallenge, LendingOnly, NoEntitlement,
      LicenceForbids
  enum Scripts derives KindlingsJsonValueCodec, KindlingsSchema:
    case Allowed, Refused
  final case class Answer(fetcher: Provider, standing: PluginStanding, said: Said, why: Problem)
      derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Oa(
      status: Option[Worklist.Status],
      url: Option[Url],
      licence: Option[Licence],
      scripts: Scripts
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
