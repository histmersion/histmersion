package com.histmersion
package domain.library.managers

import domain.automation.agents.RunService
import domain.automation.goals.{GoalRecordService, StoredGoal}
import domain.automation.managers.{Manager, ManagerService}
import domain.automation.subjects.{Goal, Subject}
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem, Problems}
import domain.library.Citekey
import domain.library.acquisition.{
  AcquisitionIssue,
  Attempt,
  AttemptService,
  BrowserAcquiring,
  Fetching,
  Recheck,
  Work,
  Worklist,
  WorklistService
}
import domain.library.sources.{Source, SourceService}
import domain.library.workflows.AcquisitionSweep
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock

import scala.annotation.tailrec
import scala.caps.SharedCapability

final class WatchBacklog(
    managers: ManagerService,
    sources: SourceService,
    worklist: WorklistService,
    attempts: AttemptService,
    goals: GoalRecordService,
    queues: QueueService,
    states: IngestBacklog.States,
    ingests: WatchKind.Ingests,
    settings: Live[IngestBacklog.Settings],
    recheck: Live[Recheck.Settings],
    clock: Clock
) extends AcquisitionSweep.Backlog:
  def known(run: RunService.Record)(using Granted.LibraryWrite): Either[Problems, Set[Work.Doi]] =
    WatchBacklog
      .managerOf(run)
      .fold[Either[Problems, Set[Work.Doi]]](Right(Set.empty))(held)

  def held(manager: Manager.Id): Either[Problems, Set[Work.Doi]] =
    managers
      .items(manager, Set.empty)
      .map(_.filter(_.kind == WatchKind.ingest).flatMap(item => WatchBacklog.doiOf(item.target)).toSet)

  def park(run: RunService.Record, pick: AcquisitionSweep.Picked)(using
      Creator,
      Granted.LibraryWrite
  ): Either[Problems, AcquisitionSweep.Backlog.Placement] =
    WatchBacklog.managerOf(run) match
      case None          => Left(WatchBacklog.Refused.NoWatcher.problems)
      case Some(manager) =>
        parked(manager, WatchBacklog.parked(run, Goal.Slug.lift.carried(run.row.target), pick), Some(run.row.id))

  def parked(
      manager: Manager.Id,
      found: IngestBacklog.Parked,
      run: Option[Id[RunJobs.Row]]
  ): Either[Problems, AcquisitionSweep.Backlog.Placement] =
    val key = Manager.Item.Key(manager, WatchKind.ingest, Manager.Item.Target.lift.carried(found.doi))
    managers.itemFor(key).flatMap {
      case Some(_) => Right(AcquisitionSweep.Backlog.Placement.Known)
      case None    =>
        managers
          .add(
            Manager.Item.Added(
              key,
              Manager.Item.Priority.none,
              None,
              states.written(Manager.Item.State.empty, found),
              Manager.Item.Origin.Selection
            )
          )
          .flatMap(item =>
            managers.appended(
              Manager.Event
                .Written(manager, Some(item.id), run, Manager.Event.Kind.Evaluated, WatchBacklog.Lines.parked(found))
            )
          )
          .map(_ => AcquisitionSweep.Backlog.Placement.Waiting)
    }

  def waiting(manager: Manager.Id): Either[Problems, WatchKind.Waiting] =
    for
      watchers <- draining
      pending <- pendingOf(watchers)
    yield WatchKind.Waiting(
      own = IngestBacklog.Count.counting(pending.filter(_.manager == manager)),
      all = IngestBacklog.Count.counting(pending)
    )

  def outlooks(asked: Vector[Manager], now: Manager.Time): Either[Problems, Map[Manager.Id, IngestBacklog.Outlook]] =
    val watchers = asked.filter(_.kind == WatchKind.kind)
    if watchers.isEmpty then Right(Map.empty)
    else
      for
        shared <- ingests.sharedLeft(now)
        cap <- ingests.sharedCap(now)
        draining <- this.draining.map(_.map(_.id).toSet)
        outlooks <- WatchBacklog.all(watchers)(watcher =>
          for
            items <- managers.items(watcher.id, Set(Manager.Item.Status.Pending, Manager.Item.Status.Held))
            today <- ingests.today(watcher.id, now)
          yield
            val ingest = items.filter(_.kind == WatchKind.ingest)
            val pending = IngestBacklog.Count.counting(ingest.filter(_.status == Manager.Item.Status.Pending))
            val lane =
              if draining.contains(watcher.id) then
                IngestBacklog.Lane(
                  backlog = pending,
                  perDay = IngestBacklog.Count.left(perDay(watcher), IngestBacklog.Count.none),
                  leftToday = IngestBacklog.Count.left(perDay(watcher), today)
                )
              else
                IngestBacklog.Lane(
                  backlog = pending,
                  perDay = IngestBacklog.Count.none,
                  leftToday = IngestBacklog.Count.none
                )
            Option.when(ingest.nonEmpty)(
              watcher.id -> IngestBacklog.Outlook(
                waiting = IngestBacklog.Count.counting(ingest),
                days = IngestBacklog.daysToDrain(
                  Vector(lane),
                  sharedPerDay = cap.filter(_ => shared.isDefined),
                  sharedLeftToday = shared
                )
              )
            )
        )
      yield outlooks.flatten.toMap

  def drain(now: Manager.Time, legal: WatchBacklog.Legal)(using
      Creator,
      Granted.LibraryWrite
  ): Either[Problems, Vector[IngestBacklog.Drained]] =
    for
      watchers <- draining
      pending <- pendingOf(watchers)
      left <- WatchBacklog.all(watchers)(watcher =>
        ingests.today(watcher.id, now).map(today => watcher.id -> IngestBacklog.Count.left(perDay(watcher), today))
      )
      shared <- ingests.sharedLeft(now)
      picks = IngestBacklog.drain(
        pending.map(item => IngestBacklog.Entry(item.id, item.manager, item.priority, item.notBefore)),
        left.toMap,
        shared,
        now,
        settings.current.drainPerTick
      )
      byId = pending.map(item => item.id -> item).toMap
      goalOf = watchers.map(watcher => watcher.id -> watcher.goal).toMap
      drained <- WatchBacklog.all(picks.flatMap(entry => byId.get(entry.id)))(item =>
        one(item, goalOf.getOrElse(item.manager, None), now, legal)
      )
      _ <-
        if drained.forall(_ == IngestBacklog.Drained.Lost) then Right(())
        else
          pendingOf(watchers)
            .flatMap(waiting => logged(WatchBacklog.Lines.drained(drained, IngestBacklog.Count.counting(waiting))))
    yield drained

  private def perDay(watcher: Manager): Manager.Config.Count =
    watcher.config.autoIngestPerDay.getOrElse(settings.current.autoIngestPerDay)

  private def draining: Either[Problems, Vector[Manager]] =
    managers.listed.map(
      _.filter(manager =>
        manager.kind == WatchKind.kind && manager.state == Manager.State.Active &&
          manager.config.autoIngest.contains(Manager.Config.Flag(literal = true))
      )
    )

  private def pendingOf(watchers: Vector[Manager]): Either[Problems, Vector[Manager.Item]] =
    WatchBacklog
      .all(watchers)(watcher => managers.items(watcher.id, Set(Manager.Item.Status.Pending)))
      .map(_.flatten.filter(_.kind == WatchKind.ingest))

  private def one(item: Manager.Item, holder: Option[Goal.Slug], now: Manager.Time, legal: WatchBacklog.Legal)(using
      Creator,
      Granted.LibraryWrite
  ): Either[Problems, IngestBacklog.Drained] =
    WatchBacklog.doiOf(item.target) match
      case None =>
        settled(item, Manager.Item.Status.Stopped, WatchBacklog.Lines.notDoi, None, IngestBacklog.Drained.Lost)
      case Some(doi) =>
        for
          parked <- states.read(item.state)
          linked = (parked.goals ++ holder.toVector).distinct
          held <- sources.holdingDois(Set(Source.Doi.lift.carried(doi)))
          drained <- held.values.toVector.sorted.headOption match
            case Some(citekey) =>
              linkedTo(linked, Goal.Link.Kind.Source, Subject.lift.carried(citekey), parked).flatMap(_ =>
                settled(
                  item,
                  Manager.Item.Status.Done,
                  WatchBacklog.Lines.known(citekey),
                  Some(Manager.Event.Kind.Evaluated),
                  IngestBacklog.Drained.Known(citekey)
                )
              )
            case None =>
              legal.ingest(doi) match
                case Right(WatchBacklog.Legal.Fetched.Ingested(citekey)) =>
                  linkedTo(linked, Goal.Link.Kind.Source, Subject.lift.carried(citekey), parked).flatMap(_ =>
                    settled(
                      item,
                      Manager.Item.Status.Done,
                      WatchBacklog.Lines.ingested(citekey, doi),
                      Some(Manager.Event.Kind.Ingested),
                      IngestBacklog.Drained.Ingested(citekey)
                    )
                  )
                case Right(WatchBacklog.Legal.Fetched.NoCopy(work, answers)) =>
                  queued(
                    item,
                    doi,
                    parked,
                    linked,
                    WatchBacklog.Lines.noCopy,
                    WatchBacklog.attempt(
                      Worklist.Time.of(clock),
                      legal.generation,
                      Attempt.Outcome.NoCopy,
                      answers,
                      Some(work)
                    )
                  )
                case Left(problems) =>
                  settings.current.retries.after(item.failures) match
                    case Manager.Retries.Next.Retry(failures, after) =>
                      retried(item, failures, Manager.Time.after(now, after), problems)
                    case Manager.Retries.Next.Stop(_) =>
                      queued(
                        item,
                        doi,
                        parked,
                        linked,
                        WatchBacklog.Lines.gaveUp(problems),
                        WatchBacklog.attempt(
                          Worklist.Time.of(clock),
                          legal.generation,
                          Attempt.Outcome.Failed(problems.map(AcquisitionIssue.of)),
                          Vector.empty,
                          None
                        )
                      )
        yield drained

  private def queued(
      item: Manager.Item,
      doi: Work.Doi,
      parked: IngestBacklog.Parked,
      linked: Vector[Goal.Slug],
      why: WatchBacklog.Why,
      attempt: Attempt
  )(using Creator, Granted.LibraryWrite): Either[Problems, IngestBacklog.Drained] =
    val creator = summon[Creator]
    val goal = linked.headOption
    for
      arrived <- worklist.acquire(
        doi,
        Worklist.Added(
          parked.acquireText.getOrElse(WatchBacklog.Lines.acquire(parked)),
          goal.map(WatchBacklog.Lines.topic),
          Worklist.Status.Open,
          None,
          None,
          goal.map(Worklist.Goal.lift.carried(_)),
          None,
          creator
        )
      )
      _ <- attempts.record(arrived.item.id, attempt, recheck.current.kept)
      _ <- linkedTo(linked, Goal.Link.Kind.QueueItem, WatchBacklog.Lines.item(arrived.item.id), parked)
      drained <- settled(
        item,
        Manager.Item.Status.Stopped,
        WatchBacklog.Lines.toAcquire(arrived.item.id, why),
        Some(Manager.Event.Kind.Evaluated),
        IngestBacklog.Drained.Queued(arrived.item.id)
      )
    yield drained

  private def retried(
      item: Manager.Item,
      failures: Manager.Item.Failures,
      until: Manager.Time,
      problems: Problems
  ): Either[Problems, IngestBacklog.Drained] =
    val outcome = WatchBacklog.Lines.retry(failures, until, problems)
    val change = Manager.Item.Change
      .of(item)
      .modify(_.status)
      .setTo(Manager.Item.Status.Held)
      .modify(_.failures)
      .setTo(failures)
      .modify(_.hold)
      .setTo(
        Some(
          Manager.Item.Hold(
            until = Some(Manager.Item.Hold.Until.at(until)),
            untilSource = None,
            reason = Manager.Item.Hold.Reason.lift.rewrapped(outcome),
            hint = None,
            untilApproval = None,
            focus = None
          )
        )
      )
      .modify(_.outcome)
      .setTo(Some(outcome))
    moved(item, change, Some(Manager.Event.Kind.Held), outcome, IngestBacklog.Drained.Retried)

  private def settled(
      item: Manager.Item,
      status: Manager.Item.Status,
      outcome: Manager.Item.Outcome,
      event: Option[Manager.Event.Kind],
      drained: IngestBacklog.Drained
  ): Either[Problems, IngestBacklog.Drained] =
    moved(
      item,
      Manager.Item.Change.of(item).modify(_.status).setTo(status).modify(_.outcome).setTo(Some(outcome)),
      event,
      outcome,
      drained
    )

  private def moved(
      item: Manager.Item,
      change: Manager.Item.Change,
      event: Option[Manager.Event.Kind],
      outcome: Manager.Item.Outcome,
      drained: IngestBacklog.Drained
  ): Either[Problems, IngestBacklog.Drained] =
    managers.transition(item.id, Manager.Item.Status.Pending, change, Manager.Item.Status.Move.Proceed) match
      case Left(problems) if problems.toVector.forall(WatchBacklog.raced) => Right(IngestBacklog.Drained.Lost)
      case Left(problems)                                                 => Left(problems)
      case Right(_)                                                       =>
        event.fold[Either[Problems, IngestBacklog.Drained]](Right(drained))(kind =>
          managers
            .appended(
              Manager.Event.Written(item.manager, Some(item.id), None, kind, Manager.Event.Text.lift.rewrapped(outcome))
            )
            .map(_ => drained)
        )

  private def linkedTo(
      linked: Vector[Goal.Slug],
      kind: Goal.Link.Kind,
      ref: Subject,
      parked: IngestBacklog.Parked
  )(using Creator): Either[Problems, Unit] =
    WatchBacklog.all(linked)(goal => goals.link(goal, kind, ref, Some(WatchBacklog.Lines.note(parked)))).map(_ => ())

  private def logged(line: QueueItem.Text)(using Creator): Either[Problems, Unit] =
    queues
      .addition(
        QueueItem.Addition(
          list = QueueItem.List.Log,
          text = line,
          topic = Some(QueueItem.Topic.day(clock)),
          status = QueueItem.Status.Open,
          reason = None,
          createdAt = None,
          goal = None,
          job = None
        )
      )
      .map(_ => ())

object WatchBacklog:
  trait Legal extends SharedCapability:
    def generation: Attempt.Generation
    def ingest(doi: Work.Doi)(using Creator, Granted.LibraryWrite): Either[Problems, Legal.Fetched]

  object Legal:
    enum Fetched derives CanEqual:
      case Ingested(citekey: Citekey)
      case NoCopy(work: Work, answers: Vector[Fetching.Answer])

  enum Refused extends Problem derives CanEqual:
    case NoWatcher
    def outcome: Outcome = Outcome.Usage
    def problems: Problems = NonEmptyVector.one(this)

  type Why = Why.T
  object Why extends Newtype[String, Pure]

  private def attempt(
      at: Worklist.Time,
      generation: Attempt.Generation,
      outcome: Attempt.Outcome,
      answers: Vector[Fetching.Answer],
      work: Option[Work]
  ): Attempt =
    Attempt(
      attemptedAt = at,
      trigger = Attempt.Trigger.WatcherBacklog,
      generation = generation,
      outcome = outcome,
      answers = answers.flatMap(BrowserAcquiring.answer),
      oa = work
        .filter(_.access == Work.Access.Open)
        .map(open =>
          Attempt.Oa(
            status = open.oaStatus.map(Attempt.Status.lift.carried(_)),
            url = open.oaUrl.map(Attempt.Url.lift.carried(_)),
            licence = open.licence.map(Attempt.Licence.lift.carried(_)),
            scripts = Attempt.Scripts.Allowed
          )
        )
    )

  private def raced(problem: Problem): Boolean = problem match
    case ManagerService.Refused.Raced(_, _, _) | ManagerService.Refused.MissingItem(_) => true
    case _                                                                             => false

  private def managerOf(run: RunService.Record): Option[Manager.Id] =
    run.row.specification.manager.map(Manager.Id.lift.rewrapped(_))

  private def doiOf(target: Manager.Item.Target): Option[Work.Doi] =
    Work.Doi.parsed(Work.Written.lift.carried(target))

  private def parked(run: RunService.Record, goal: Goal.Slug, pick: AcquisitionSweep.Picked): IngestBacklog.Parked =
    IngestBacklog.Parked(
      doi = pick.candidate.doi,
      title = pick.candidate.title,
      year = pick.candidate.year,
      authors = pick.candidate.authors,
      venue = pick.candidate.venue,
      goals = Vector(goal),
      why = IngestBacklog.Why.lift.carried(pick.why),
      foundBy = Some(Lines.foundBy(run)),
      acquireText = Some(pick.acquire(goal))
    )

  private def all[A, B](values: Vector[A])(step: A => Either[Problems, B]): Either[Problems, Vector[B]] =
    @tailrec def loop(rest: List[A], done: Vector[B]): Either[Problems, Vector[B]] = rest match
      case Nil          => Right(done)
      case head :: tail =>
        step(head) match
          case Left(problems) => Left(problems)
          case Right(value)   => loop(tail, done :+ value)
    loop(values.toList, Vector.empty)

  private object Lines extends Newtype[String, Pure]:
    private def raw[A, C](value: A)(using Newtype.Lift[A, String, C]): String = unwrap(lift.carried(value))
    private def said(problems: Problems): String = problems.toVector.map(_.toString).mkString("; ")
    def foundBy(record: RunService.Record): IngestBacklog.FoundBy =
      IngestBacklog.FoundBy.lift.carried(carry(record.row.id.shown))
    def parked(found: IngestBacklog.Parked): Manager.Event.Text = Manager.Event.Text.lift.carried(
      carry(
        s"${raw(found.doi)} (ingest backlog): ${raw(found.title).take(200)} — legal open access, waits for a day's ingest allowance"
      )
    )
    def notDoi: Manager.Item.Outcome = Manager.Item.Outcome("stopped: its target is not a DOI")
    def known(citekey: Citekey): Manager.Item.Outcome =
      Manager.Item.Outcome.lift.carried(carry(s"in the corpus already: [[${citekey.shown}]]"))
    def ingested(citekey: Citekey, doi: Work.Doi): Manager.Item.Outcome =
      Manager.Item.Outcome.lift.carried(
        carry(s"ingested [[${citekey.shown}]] from the backlog (legal open access) — https://doi.org/${raw(doi)}")
      )
    def noCopy: Why = Why("no legal copy")
    def gaveUp(problems: Problems): Why = Why.lift.carried(carry(s"gave up: ${said(problems)}"))
    def toAcquire(id: Worklist.Id, why: Why): Manager.Item.Outcome =
      Manager.Item.Outcome.lift.carried(carry(s"to the acquisition list (#${id.shown}): ${raw(why)}"))
    def retry(failures: Manager.Item.Failures, until: Manager.Time, problems: Problems): Manager.Item.Outcome =
      Manager.Item.Outcome.lift.carried(
        carry(s"not ingested (${failures.shown} failure(s)): ${said(problems)}; again after ${until.shown}".take(1000))
      )
    def acquire(parked: IngestBacklog.Parked): Worklist.Text =
      Worklist.Text.lift.carried(
        carry(s"${raw(parked.title)}. https://doi.org/${raw(parked.doi)} (open access) — ${raw(parked.why)}")
      )
    def topic(goal: Goal.Slug): Worklist.Topic = Worklist.Topic.lift.carried(carry(s"goal ${raw(goal)}"))
    def item(id: Worklist.Id): Subject = Subject.lift.carried(carry(id.shown))
    def note(parked: IngestBacklog.Parked): StoredGoal.Notes =
      StoredGoal.Notes.lift.carried(carry(s"found by a watcher sweep: ${raw(parked.why)}".take(500)))
    def drained(drained: Vector[IngestBacklog.Drained], waiting: IngestBacklog.Count): QueueItem.Text =
      val ingested = drained.collect { case IngestBacklog.Drained.Ingested(citekey) => citekey }
      val queued = drained.collect { case IngestBacklog.Drained.Queued(id) => id }
      val known = drained.count {
        case IngestBacklog.Drained.Known(_) => true
        case IngestBacklog.Drained.Ingested(_) | IngestBacklog.Drained.Queued(_) | IngestBacklog.Drained.Retried |
            IngestBacklog.Drained.Lost =>
          false
      }
      val retried = drained.count(_ == IngestBacklog.Drained.Retried)
      QueueItem.Text.lift.carried(
        carry(
          (s"ingest backlog: ${ingested.size.toString} ingested (legal open access${ingested.map(key => s" [[${key.shown}]]").mkString})" +
            (if queued.isEmpty then ""
             else
               s", ${queued.size.toString} to the acquisition list (no legal copy: ${queued.map(id => s"#${id.shown}").mkString(", ")})") +
            (if known > 0 then s", ${known.toString} in the corpus already" else "") +
            (if retried > 0 then s", ${retried.toString} to try again later" else "") +
            s"; ${waiting.shown} waiting").take(1000)
        )
      )
