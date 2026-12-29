package com.histmersion
package domain.library.acquisition

import api.kernel.contribution.PluginStanding as WireStanding
import api.kernel.problem.Problem as WireProblem
import api.kernel.time.Year as WireYear
import api.library.acquisition.{Candidate as WireCandidate, Research as WireResearch, Worklist as WireWorklist}
import domain.kernel.contribution.PluginContribution
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.paging.Paging
import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector
import util.runtime.Live

import java.time.Clock

final class AcquisitionControllers(
    worklist: WorklistService,
    candidates: CandidateService,
    attempts: AttemptService,
    clock: Clock,
    verdictSettings: Live[Verdict.Settings],
    generation: Live[Option[Attempt.Generation]],
    candidateLimits: Live[CandidateService.Limits],
    facts: AcquisitionFacts,
    otherWork: OpenWorkControllers,
    contributions: PluginContribution.Directory
):
  import AcquisitionControllers.*

  def list(
      all: Option[WireWorklist.All],
      limit: Option[WireWorklist.Limit],
      before: Option[WireWorklist.Id]
  )(using Granted.LibraryRead): Either[Problems, WireWorklist.Listed] =
    val scope =
      if all.contains(WireWorklist.All(literal = true)) then Worklist.Scope.All else Worklist.Scope.Open
    for
      page <-
        if limit.isEmpty && before.isEmpty then worklist.list(scope).map(Worklist.Page(_, None))
        else
          worklist.page(
            Worklist.Window(
              scope = scope,
              size = candidateLimits.current.size(limit.map(Paging.Asked.lift.carried(_))),
              before = before.map(Worklist.Id.lift.carried(_))
            )
          )
      items = page.items
      checks <- attempts.of(items.map(_.id))
    yield WireWorklist.Listed(
      WireWorklist.Name("acquire"),
      items.map(wire),
      items.flatMap { item =>
        val history = checks.getOrElse(item.id, Vector.empty)
        WireWorklist.Check.of(
          WireWorklist.Id.lift.carried(item.id),
          history.map(wireAttempt(_, contributions)),
          WireWorklist.Tries.lift.carried(Attempt.Tries.of(history))
        )
      },
      Vector.empty,
      page.older.map(WireWorklist.Id.lift.carried(_))
    )

  def add(input: WireWorklist.New, requested: Creator)(using Granted.LibraryWrite): Either[Problems, WireWorklist] =
    status(input.status).flatMap { selected =>
      worklist
        .add(
          Worklist.Added(
            text = Worklist.Text.lift.carried(input.text),
            topic = input.topic.map(Worklist.Topic.lift.carried(_)),
            status = selected.getOrElse(Worklist.Status.Open),
            reason = input.reason.map(Worklist.Reason.lift.carried(_)),
            created = input.createdAt.map(Worklist.Time.lift.carried(_)),
            goal = input.goal.map(Worklist.Goal.lift.carried(_)),
            job = input.job.map(Worklist.Job.lift.carried(_)),
            creator = Worklist.queuedBy(requested)
          )
        )
        .map(wire)
    }

  def listed(
      goal: Option[WireWorklist.Goal],
      state: Option[WireCandidate.State],
      limit: Option[WireCandidate.Limit],
      offset: Option[WireCandidate.Offset]
  )(using Granted.LibraryRead): Either[Problems, WireCandidate.Listed] =
    candidateState(state.getOrElse(WireCandidate.State("new"))).flatMap { selected =>
      val from =
        offset.map(Candidate.Offset.lift.carried(_)).map(Candidate.Offset.normalized).getOrElse(Candidate.Offset.start)
      val selectedGoal = goal.map(Worklist.Goal.lift.carried(_)).flatMap(Worklist.Goal.normalized)
      candidates
        .list(
          CandidateService.Asked(
            selectedGoal,
            selected,
            candidateLimits.current.size(limit.map(Paging.Asked.lift.carried(_))),
            from
          )
        )
        .map(page =>
          WireCandidate.Listed(
            selectedGoal.map(WireWorklist.Goal.lift.carried(_)),
            WireCandidate.State.lift.carried(selected.wire),
            page.candidates.map(wireCandidate),
            page.counts.map(c =>
              WireCandidate
                .Tally(WireCandidate.State.lift.carried(c.state.wire), WireCandidate.Count.lift.carried(c.count))
            ),
            WireCandidate.Offset.lift.carried(from),
            page.next.map(WireCandidate.Offset.lift.carried(_))
          )
        )
    }

  def mark(input: WireCandidate.Mark)(using Granted.LibraryWrite): Either[Problems, WireCandidate.Marked] =
    candidateState(input.state).flatMap(selected =>
      candidates
        .mark(input.ids.map(Candidate.Id.lift.carried(_)), selected)
        .map(count =>
          WireCandidate.Marked(WireCandidate.State.lift.carried(selected.wire), WireCandidate.Count.lift.carried(count))
        )
    )

  def watches(goal: WireWorklist.Goal)(using Granted.LibraryRead): Either[Problems, Vector[WireCandidate.Watch]] =
    candidates
      .watches(Worklist.Goal.lift.carried(goal))
      .map(_.map(AcquisitionControllers.watch))

  def state(who: Option[WireResearch.Who], goal: Option[WireWorklist.Goal], kind: Option[WireResearch.Kind])(using
      Granted.LibraryRead
  ): Either[Problems, WireResearch.State] =
    val now = Worklist.Time.of(clock)
    for
      _ <- Either.cond(
        who.forall(w => w == WireResearch.Who("owner") || w == WireResearch.Who("agents")),
        (),
        unknown(Worklist.Field.Who)
      )
      _ <- Either.cond(
        kind.forall(k =>
          Vector(
            WireResearch.Kind("acquisition"),
            WireResearch.Kind("decision"),
            WireResearch.Kind("task"),
            WireResearch.Kind("run")
          ).contains(k)
        ),
        (),
        unknown(Worklist.Field.Kind)
      )
      judged <-
        if kind.exists(_ != WireResearch.Kind("acquisition")) then Right(Vector.empty[Judged])
        else acquisitionState(goal, now)
      other <-
        if kind.contains(WireResearch.Kind("acquisition")) then Right(Vector.empty)
        else otherWork.read(now, goal, kind)
    yield
      val acquisitions = judged.map { judged =>
        val item = judged.item
        val history = judged.history
        val verdict = judged.verdict
        WireResearch.Item.Acquisition(
          WireWorklist.Id.lift.carried(item.id),
          WireWorklist.Text.lift.carried(item.text),
          wireVerdict(verdict),
          history.headOption.map(a => WireWorklist.At.lift.carried(a.attemptedAt)),
          WireWorklist.Tries.lift.carried(Attempt.Tries.of(history)),
          Some(creation(item.creator)),
          item.goal.map(WireWorklist.Goal.lift.carried(_))
        ) -> verdict.actor
      }
      val combined = other.collect { case pair @ (WireResearch.Item.Decision(_, _), _) => pair } ++ acquisitions ++
        other.filter { case (WireResearch.Item.Decision(_, _), _) => false; case _ => true }
      val totals = WireResearch.Totals(
        owner = count(combined.filter(_._2 == Worklist.Actor.Person)),
        agents = count(combined.filter(_._2 == Worklist.Actor.Agents))
      )
      val selected = combined.filter((_, actor) =>
        who.forall(w => (w == WireResearch.Who("owner")) == (actor == Worklist.Actor.Person))
      )
      WireResearch.State(
        totals,
        selected.map(_._1),
        WireWorklist.At.lift.carried(now)
      )

  private def acquisitionState(goal: Option[WireWorklist.Goal], now: Worklist.Time)(using
      Granted.LibraryRead
  ): Either[Problems, Vector[Judged]] =
    for
      currentGeneration <- generation.current.toRight(NonEmptyVector.one(Worklist.Problem.Unavailable))
      open <- facts.open()
    yield open
      .filter(fact => goal.forall(g => fact.item.goal.contains(Worklist.Goal.lift.carried(g))))
      .map(fact => Judged(fact.item, fact.attempts, fact.verdict(currentGeneration, verdictSettings.current, now)))

  def why(id: WireWorklist.Id)(using Granted.LibraryRead): Either[Problems, WireResearch.History] =
    for
      currentGeneration <- generation.current.toRight(NonEmptyVector.one(Worklist.Problem.Unavailable))
      item <- worklist.find(Worklist.Id.lift.carried(id))
      _ <- Either.cond(item.status == Worklist.Status.Open, (), NonEmptyVector.one(Worklist.Problem.NotOpen(item.id)))
      fact <- facts.one(item)
    yield
      val history = fact.attempts
      WireResearch.History(
        id,
        WireWorklist.Text.lift.carried(item.text),
        wireVerdict(
          fact.verdict(
            currentGeneration,
            verdictSettings.current,
            Worklist.Time.of(clock)
          )
        ),
        history.map(wireAttempt(_, contributions))
      )

object AcquisitionControllers:
  final private case class Judged(item: Worklist.Item, history: Vector[Attempt], verdict: Verdict)
  def watch(watch: Candidate.Watch): WireCandidate.Watch = WireCandidate.Watch(
    goal = WireWorklist.Goal.lift.carried(watch.key.goal),
    kind = WireCandidate.Kind.lift.carried(watch.key.kind.wire),
    subject = WireCandidate.Subject.lift.carried(watch.key.subject),
    index = WireCandidate.Index.lift.carried(watch.key.index),
    watermark = watch.watermark,
    lastRun = watch.lastRun.map(WireWorklist.At.lift.carried(_)),
    lastError = watch.lastError.map(_.map(issue)),
    lastFound = WireCandidate.Count.lift.carried(watch.lastFound)
  )
  private def count[A](all: Vector[A]): WireCandidate.Count =
    WireCandidate.Count.lift.carried(Candidate.Count.ofSize(all))
  private def unknown(field: Worklist.Field): Problems = NonEmptyVector.one(Worklist.Problem.Unknown(field))
  private def status(raw: Option[WireWorklist.Status]): Either[Problems, Option[Worklist.Status]] =
    raw.fold[Either[Problems, Option[Worklist.Status]]](Right(None))(word =>
      Worklist.Status
        .parse(Worklist.Status.Wire.lift.carried(word))
        .toRight(unknown(Worklist.Field.Status))
        .map(Some(_))
    )
  private def candidateState(raw: WireCandidate.State): Either[Problems, Candidate.State] =
    Candidate.State.parse(Candidate.State.Wire.lift.carried(raw)).toRight(unknown(Worklist.Field.CandidateState))
  def wire(item: Worklist.Item): WireWorklist = WireWorklist(
    id = WireWorklist.Id.lift.carried(item.id),
    list = WireWorklist.Name("acquire"),
    text = WireWorklist.Text.lift.carried(item.text),
    topic = item.topic.map(WireWorklist.Topic.lift.carried(_)),
    status = WireWorklist.Status.lift.carried(item.status.wire),
    reason = item.reason.map(WireWorklist.Reason.lift.carried(_)),
    createdAt = Some(WireWorklist.At.lift.carried(item.created)),
    doneAt = item.done.map(WireWorklist.At.lift.carried(_)),
    goal = item.goal.map(WireWorklist.Goal.lift.carried(_)),
    createdBy = item.createdBy.map(WireWorklist.Job.lift.carried(_)),
    closedBy = item.closedBy.map(WireWorklist.Job.lift.carried(_)),
    creator = Some(creation(item.creator)),
    actor = item.actor.map(a => WireWorklist.Actor.lift.carried(a.wire))
  )

  private def recorded[A](part: Creator.Part[A]): Option[A] = part match
    case Creator.Part.Known(value) => Some(value)
    case Creator.Part.Unrecorded   => None
  private def surface(surface: Creator.Surface): WireWorklist.Label = surface match
    case Creator.Surface.Rest     => WireWorklist.Label("rest")
    case Creator.Surface.Mcp      => WireWorklist.Label("mcp")
    case Creator.Surface.Cli      => WireWorklist.Label("cli")
    case Creator.Surface.Web      => WireWorklist.Label("web")
    case Creator.Surface.Internal => WireWorklist.Label("internal")
  private def agent(agent: Creator.Agent): WireWorklist.Agent = agent match
    case Creator.Agent.Code =>
      WireWorklist.Agent(kind = WireWorklist.Label("code"), definition = None, provider = None, model = None)
    case Creator.Agent.Model(definition, provider, model) =>
      WireWorklist.Agent(
        kind = WireWorklist.Label("model"),
        definition = Some(WireWorklist.Label.lift.carried(definition)),
        provider = Some(WireWorklist.Label.lift.carried(provider)),
        model = Some(WireWorklist.Label.lift.carried(model))
      )
    case Creator.Agent.RunModels(definition) =>
      WireWorklist.Agent(
        kind = WireWorklist.Label("model"),
        definition = definition.map(WireWorklist.Label.lift.carried(_)),
        provider = None,
        model = None
      )
  private[acquisition] def creation(by: Creator): WireWorklist.Creation = by match
    case Creator.Manual(via) =>
      WireWorklist.Creation(
        kind = WireWorklist.Label("manual"),
        surface = recorded(via).map(surface),
        plugin = None,
        workflow = None,
        agent = None,
        job = None
      )
    case Creator.Unattributed(via) =>
      WireWorklist.Creation(
        kind = WireWorklist.Label("unattributed"),
        surface = Some(surface(via)),
        plugin = None,
        workflow = None,
        agent = None,
        job = None
      )
    case Creator.Unknown(job) =>
      WireWorklist.Creation(
        kind = WireWorklist.Label("unknown"),
        surface = None,
        plugin = None,
        workflow = None,
        agent = None,
        job = job.map(WireWorklist.Job.lift.carried(_))
      )
    case Creator.Automated(plugin, workflow, byAgent, via) =>
      WireWorklist.Creation(
        kind = WireWorklist.Label("automated"),
        surface = recorded(via).map(surface),
        plugin = recorded(plugin).map(WireWorklist.Label.lift.carried(_)),
        workflow = recorded(workflow).map(WireWorklist.Label.lift.carried(_)),
        agent = recorded(byAgent).map(agent),
        job = None
      )

  private def wireCandidate(c: Candidate): WireCandidate = WireCandidate(
    WireCandidate.Id.lift.carried(c.id),
    WireWorklist.Goal.lift.carried(c.goal),
    WireCandidate.Doi.lift.carried(c.doi),
    WireCandidate.Title.lift.carried(c.title),
    c.year.map(WireYear.lift.carried(_)),
    c.authors.map(WireCandidate.Author.lift.carried(_)),
    c.venue.map(WireCandidate.Venue.lift.carried(_)),
    c.abstractText.map(WireCandidate.Abstract.lift.carried(_)),
    if c.isOa == Candidate.OpenAccess.Open then WireCandidate.OpenAccess(literal = true)
    else WireCandidate.OpenAccess(literal = false),
    c.arxivId.map(WireCandidate.Arxiv.lift.carried(_)),
    c.foundBy.map(WireCandidate.FoundBy.lift.carried(_)),
    WireCandidate.State.lift.carried(c.state.wire),
    WireWorklist.At.lift.carried(c.firstSeen),
    WireWorklist.At.lift.carried(c.lastSeen)
  )

  private def issue(why: AcquisitionIssue): WireProblem = WireProblem(
    WireProblem.Group.lift.carried(why.group),
    WireProblem.Case.lift.carried(why.kind),
    WireProblem.Text.lift.carried(why.text)
  )
  private[acquisition] def wireVerdict(verdict: Verdict): WireResearch.Verdict = verdict match
    case Verdict.Unchecked(due)     => WireResearch.Verdict.Unchecked(WireWorklist.At.lift.carried(due))
    case Verdict.Converting(source) =>
      WireResearch.Verdict.Converting(source.map(WireResearch.Provider.lift.carried(_)))
    case Verdict.Retrying(failures, next, last) =>
      WireResearch.Verdict.Retrying(
        WireCandidate.Count.lift.carried(failures),
        WireWorklist.At.lift.carried(next),
        last.map(issue)
      )
    case Verdict.Stuck(failures, since, last) =>
      WireResearch.Verdict.Stuck(
        WireCandidate.Count.lift.carried(failures),
        WireWorklist.At.lift.carried(since),
        last.map(issue)
      )
    case Verdict.ManualDownload(url) => WireResearch.Verdict.ManualDownload(url.map(WireResearch.Url.lift.carried(_)))
    case Verdict.Borrow              => WireResearch.Verdict.Borrow
    case Verdict.NoFreeCopy(recheck) => WireResearch.Verdict.NoFreeCopy(WireWorklist.At.lift.carried(recheck))
    case Verdict.NoIdentifier        => WireResearch.Verdict.NoIdentifier
  private def standing(fetcher: Attempt.Provider, contributions: PluginContribution.Directory): WireStanding =
    contributions.standing(
      PluginContribution(PluginContribution.Kind.Fetcher, PluginContribution.Id.lift.rewrapped(fetcher))
    ) match
      case PluginContribution.Standing.Installed(plugin) =>
        WireStanding.Installed(WireStanding.Plugin.lift.carried(plugin))
      case PluginContribution.Standing.Known(plugin) => WireStanding.Known(WireStanding.Plugin.lift.carried(plugin))
      case PluginContribution.Standing.NotInstalled  => WireStanding.NotInstalled

  private def wireAttempt(attempt: Attempt, contributions: PluginContribution.Directory): WireResearch.Attempt =
    val outcome = attempt.outcome match
      case Attempt.Outcome.Closed(citekey) => WireResearch.Outcome.Closed(WireWorklist.Label.lift.carried(citekey))
      case Attempt.Outcome.Fetched(source) => WireResearch.Outcome.Fetched(WireResearch.Provider.lift.carried(source))
      case Attempt.Outcome.NoCopy          => WireResearch.Outcome.NoCopy
      case Attempt.Outcome.Failed(why)     => WireResearch.Outcome.Failed(why.map(issue))
      case Attempt.Outcome.Legacy(note, checks) =>
        WireResearch.Outcome.OldCheck(
          note.map(WireWorklist.Reason.lift.carried(_)),
          WireWorklist.Tries.lift.carried(checks)
        )
      case Attempt.Outcome.Unreadable(trigger, written, why) =>
        WireResearch.Outcome.Unreadable(
          WireResearch.Word.lift.carried(trigger),
          WireResearch.Word.lift.carried(written),
          why.map(issue)
        )
    WireResearch.Attempt(
      WireWorklist.At.lift.carried(attempt.attemptedAt),
      attempt.trigger match
        case Attempt.Trigger.PersonIngest   => WireResearch.Trigger.PersonIngest
        case Attempt.Trigger.WatcherBacklog => WireResearch.Trigger.WatcherBacklog
        case Attempt.Trigger.Recheck        => WireResearch.Trigger.Recheck
        case Attempt.Trigger.Legacy         => WireResearch.Trigger.OldCheck
        case Attempt.Trigger.Unread         => WireResearch.Trigger.Unreadable
      ,
      WireResearch.Generation.lift.carried(attempt.generation),
      outcome,
      attempt.answers.map(a =>
        WireResearch.Answer(
          WireResearch.Provider.lift.carried(a.fetcher),
          standing(a.fetcher, contributions),
          a.said match
            case Attempt.Said.NoIdentifier   => WireResearch.Said.NoIdentifier
            case Attempt.Said.NotHeld        => WireResearch.Said.NotHeld
            case Attempt.Said.Unanswered     => WireResearch.Said.Unanswered
            case Attempt.Said.RateLimited    => WireResearch.Said.RateLimited
            case Attempt.Said.Unconfigured   => WireResearch.Said.Unconfigured
            case Attempt.Said.BotChallenge   => WireResearch.Said.BotChallenge
            case Attempt.Said.LendingOnly    => WireResearch.Said.LendingOnly
            case Attempt.Said.NoEntitlement  => WireResearch.Said.NoEntitlement
            case Attempt.Said.LicenceForbids => WireResearch.Said.LicenceForbids
          ,
          issue(a.why)
        )
      ),
      attempt.oa.map(o =>
        WireResearch.Oa(
          o.status.map(WireWorklist.Status.lift.carried(_)),
          o.url.map(WireResearch.Url.lift.carried(_)),
          o.licence.map(WireResearch.Licence.lift.carried(_)),
          o.scripts match
            case Attempt.Scripts.Allowed => WireResearch.Scripts.Allowed
            case Attempt.Scripts.Refused => WireResearch.Scripts.Refused
        )
      )
    )
