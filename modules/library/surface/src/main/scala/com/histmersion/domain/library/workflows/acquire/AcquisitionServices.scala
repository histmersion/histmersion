package com.histmersion
package domain.library.workflows.acquire

import domain.automation.agents.{RunOptions, RunService, RunSteps}
import domain.automation.goals.{GoalRecordService, GoalService, StoredGoal}
import domain.automation.subjects.{Goal, Subject}
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.paging.Paging
import domain.kernel.principal.Principal
import domain.kernel.problem.{Problem, Problems}
import domain.library.Citekey
import domain.library.acquisition.{
  Acquiring,
  AcquisitionIssue,
  Assessment,
  Candidate,
  CandidateService,
  Discovery,
  Sweeping,
  Work,
  Worklist,
  WorklistService
}
import domain.library.citations.Edge
import domain.library.ingest.Ingest
import domain.library.sources.{Source, SourceService}
import domain.library.workflows.AcquisitionSweep
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import operations.registry.Answers
import util.database.Savepoints
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock

final class AcquisitionServices(
    goals: GoalService,
    goalRecords: GoalRecordService,
    sources: SourceService,
    candidates: CandidateService,
    publication: Sweeping.Publication,
    ingestion: Ingest.Queue.Publication,
    assessments: Assessment.Publication,
    worklist: WorklistService,
    queues: QueueService,
    transaction: Savepoints,
    authorizer: Authorizer,
    answers: Answers,
    settings: Live[AcquisitionSweep.Settings],
    options: RunOptions.Reader,
    backlogs: Option[AcquisitionSweep.Backlog],
    ingests: AcquisitionSweep.Ingests,
    clock: Clock
) extends AcquisitionSweep.Owner:
  def parking: AcquisitionSweep.Routing =
    if backlogs.nonEmpty then AcquisitionSweep.Routing.Backlog else AcquisitionSweep.Routing.Queue

  def ingest(run: RunService.Record, pick: AcquisitionSweep.Picked, prepared: AcquisitionSweep.Prepared)(using
      creator: Creator
  ): Either[Problems, AcquisitionSweep.Published] = writing(run) {
    for
      existing <- sources.get(prepared.citekey) match
        case Right(source)                                                           => Right(Some(source))
        case Left(problems) if problems.toVector.forall(AcquisitionServices.missing) => Right(None)
        case Left(problems)                                                          => Left(problems)
      source <- existing match
        case None =>
          sources.put(
            prepared.citekey,
            Acquiring.put(
              prepared.citekey,
              Some(pick.candidate.doi),
              Some(prepared.work),
              Some(prepared.file),
              prepared.references
            ),
            creator
          )
        case Some(source) =>
          sources.edges(source.citekey).flatMap { wired =>
            val fresh = prepared.references
              .filterNot(to => wired.outgoing.contains(Edge.Outgoing(Edge.Name.of(to), Edge.Kind.References)))
            sources.patch(
              source.citekey,
              Acquiring
                .patch(Some(pick.candidate.doi), Some(prepared.work), Some(prepared.file), fresh)
                .modify(_.expected)
                .setTo(Some(source.updated)),
              creator
            )
          }
      job <- ingestion.publish(prepared.original)
      _ <- prepared.file.licence
        .map(Source.Licence.lift.carried(_))
        .flatMap(Source.Licence.named)
        .fold[Either[Problems, Unit]](Right(()))(licence => sources.licensed(source.citekey, licence).map(_ => ()))
      checked <- prepared.assessment.fold[Either[Problems, Vector[RunJobs.Warning]]](Right(Vector.empty)) { report =>
        transaction
          .attempt(
            assessments.settle(
              report.modify(_.citekey).setTo(Some(source.citekey)),
              Discovery.Mode.Apply,
              Assessment.Force.Respect,
              creator
            )
          )
          .map {
            case Right(_)       => Vector.empty
            case Left(problems) => Vector(AcquisitionServices.Text.assessment(source.citekey, problems, answers))
          }
      }
      _ <- goalRecords.link(
        goalOf(run),
        Goal.Link.Kind.Source,
        Subject.lift.carried(source.citekey),
        Some(AcquisitionServices.Text.ingested(pick))
      )
      brought = AcquisitionSweep.Ingested(pick.candidate.doi, AcquisitionSweep.Ingested.Source.Stored(source.citekey))
      _ <- if run.row.specification.manager.isEmpty then Right(()) else ingests.ingested(run, brought)
    yield AcquisitionSweep.Published(brought, Some(job.id), checked)
  }

  def load(run: RunService.Record): Either[Problems, AcquisitionSweep.Loaded] = writing(run) {
    for
      state <- goals.snapshot
      goal <- GoalRecordService.located(state, goalOf(run))
    yield
      val linked = goal.links
        .filter(_.kind == Goal.Link.Kind.Query)
        .map(link => AcquisitionSweep.Text.lift.carried(link.ref))
        .distinct
      AcquisitionSweep.Loaded(
        goal.goal.title,
        goal.notes.map(AcquisitionSweep.Text.lift.carried(_)),
        if linked.isEmpty then Vector(AcquisitionSweep.Text.lift.carried(goal.goal.title)) else linked
      )
  }

  def discover(
      run: RunService.Record,
      read: AcquisitionSweep.Read,
      writes: RunSteps.Writes,
      observations: RunSteps.Observations
  )(using Creator): Either[Problems, AcquisitionSweep.Discovery] = writing(run) {
    val _ = writes
    read.search match
      case AcquisitionSweep.Search.Live(found, warnings) =>
        for
          _ <- warn(observations, warnings)
          queued <- queuedDois(run)
          held <- sources.holdingDois(found.flatMap(_.work.candidateDoi).map(Source.Doi.lift.carried(_)).toSet)
          fresh = AcquisitionSweep.discover(
            found,
            corpus = held.keySet.map(Work.Doi.lift.carried(_)),
            queued = queued,
            settings.current.bounds
          )
        yield AcquisitionSweep.Discovery(read.loaded, fresh.offered, fresh.skipped, Vector.empty)
      case AcquisitionSweep.Search.Stored(prepared) =>
        for
          report <- if run.row.dry == RunJobs.Dry.Yes then Right(prepared.report) else publication.publish(prepared)
          _ <- warn(
            observations,
            report.watches.flatMap(watch => watch.lastError.map(AcquisitionServices.Text.watch(watch, _)))
          )
          size <- Paging.Size.lift
            .parsed(settings.current.bounds.candidates)
            .left
            .map(_ => NonEmptyVector.one(AcquisitionSweep.Refused.CandidateLimit))
          page <- candidates.list(
            CandidateService.Asked(
              Some(Worklist.Goal.lift.carried(goalOf(run))),
              Candidate.State.New,
              size,
              Candidate.Offset.start
            )
          )
          queued <- queuedDois(run)
          held <- sources.holdingDois(page.candidates.map(row => Source.Doi.lift.carried(row.doi)).toSet)
          inCorpus = held.keySet.map(Work.Doi.lift.carried(_))
          offered = page.candidates.filterNot(row =>
            queued.contains(Work.Doi.lift.carried(row.doi)) || inCorpus.contains(Work.Doi.lift.carried(row.doi))
          )
          skipped = report.skipped.map((reason, count) =>
            AcquisitionSweep.Skipped(
              (reason match
                case Sweeping.Skipped.NoDoi     => AcquisitionSweep.LeftOut.NoDoi
                case Sweeping.Skipped.Retracted => AcquisitionSweep.LeftOut.Retracted
                case Sweeping.Skipped.Known     => AcquisitionSweep.LeftOut.Known
              ),
              AcquisitionSweep.Count.lift.carried(count)
            )
          ) ++
            Option.when(page.candidates.exists(row => queued.contains(Work.Doi.lift.carried(row.doi))))(
              AcquisitionSweep.Skipped(
                AcquisitionSweep.LeftOut.AlreadyQueued,
                AcquisitionSweep.Count.of(
                  page.candidates.filter(row => queued.contains(Work.Doi.lift.carried(row.doi)))
                )
              )
            ) ++
            Option.when(page.candidates.exists(row => inCorpus.contains(Work.Doi.lift.carried(row.doi))))(
              AcquisitionSweep.Skipped(
                AcquisitionSweep.LeftOut.InCorpus,
                AcquisitionSweep.Count.of(
                  page.candidates.filter(row => inCorpus.contains(Work.Doi.lift.carried(row.doi)))
                )
              )
            )
          queries = report.watches
            .filter(_.key.kind == Candidate.WatchKind.Query)
            .map(watch => AcquisitionSweep.Text.lift.carried(watch.key.subject))
            .distinct
        yield AcquisitionSweep.Discovery(
          AcquisitionSweep.Loaded(read.loaded.title, read.loaded.notes, queries),
          offered.map(AcquisitionServices.offered(_, settings.current.bounds)),
          skipped,
          offered.map(row => AcquisitionSweep.Stored(Work.Doi.lift.carried(row.doi), row.id))
        )
  }

  def seen(
      run: RunService.Record,
      discovered: AcquisitionSweep.Discovery,
      ranked: AcquisitionSweep.Checked,
      writes: RunSteps.Writes
  )(using Creator): Either[Problems, AcquisitionSweep.Count] = writing(run) {
    val picked = ranked.picks.map(_.candidate.doi).toSet
    val (queued, seen) = discovered.stored.partition(row => picked.contains(row.doi))
    val queuedIds = queued.map(_.id)
    val seenIds = seen.map(_.id)
    writes.write(Documents.seen(queued = queuedIds, seen = seenIds)) {
      for
        queued <- candidates.mark(queuedIds, Candidate.State.Queued)
        seen <- candidates.mark(seenIds, Candidate.State.Seen)
      yield AcquisitionSweep.Count.total(
        Vector(AcquisitionSweep.Count.lift.carried(queued), AcquisitionSweep.Count.lift.carried(seen))
      )
    }(AcquisitionSweep.Count.of(queuedIds ++ seenIds))
  }

  def backlog(
      run: RunService.Record,
      loaded: AcquisitionSweep.Loaded,
      picks: Vector[AcquisitionSweep.Picked],
      writes: RunSteps.Writes,
      observations: RunSteps.Observations
  )(using Creator): Either[Problems, AcquisitionSweep.Parked] = writing(run) {
    val _ = loaded
    val _ = observations
    backlogs.toRight(NonEmptyVector.one(AcquisitionSweep.Refused.BacklogUnavailable)).flatMap { owner =>
      picks
        .foldLeft[Either[Problems, Vector[AcquisitionSweep.Backlog.Placement]]](Right(Vector.empty))((before, pick) =>
          for
            kept <- before
            placed <- writes
              .write(Documents.work(pick))(owner.park(run, pick))(AcquisitionSweep.Backlog.Placement.Waiting)
          yield kept :+ placed
        )
        .map(placed =>
          AcquisitionSweep.Parked(
            waiting = AcquisitionSweep.Count.of(placed.filter(_ == AcquisitionSweep.Backlog.Placement.Waiting)),
            known = AcquisitionSweep.Count.of(placed.filter(_ == AcquisitionSweep.Backlog.Placement.Known))
          )
        )
    }
  }

  def queue(
      run: RunService.Record,
      loaded: AcquisitionSweep.Loaded,
      picks: Vector[AcquisitionSweep.Picked],
      writes: RunSteps.Writes,
      observations: RunSteps.Observations
  )(using creator: Creator): Either[Problems, AcquisitionSweep.Count] = writing(run) {
    val _ = loaded
    picks
      .foldLeft[Either[Problems, Vector[Worklist.Arrival]]](Right(Vector.empty))((before, pick) =>
        before.flatMap { kept =>
          val text = pick.acquire(goalOf(run))
          for
            prior <- worklist.list(Worklist.Scope.All)
            changed <- transaction.attempt(writes.write(Documents.queued(text)) {
              for
                arrived <- worklist.acquire(
                  pick.candidate.doi,
                  Worklist.Added(
                    text,
                    Some(AcquisitionServices.Text.topic(run)),
                    Worklist.Status.Open,
                    None,
                    None,
                    Some(Worklist.Goal.lift.carried(goalOf(run))),
                    Some(AcquisitionServices.Text.job(run)),
                    creator
                  )
                )
                _ <- goalRecords.link(
                  goalOf(run),
                  Goal.Link.Kind.QueueItem,
                  AcquisitionServices.Text.item(arrived.item.id),
                  Some(StoredGoal.Notes.lift.carried(pick.candidate.doi))
                )
              yield arrived.arrival
            }(if Worklist.naming(prior, pick.candidate.doi).isEmpty then Worklist.Arrival.Added
            else Worklist.Arrival.Existing))
            next <- changed match
              case Right(arrival) => Right(kept :+ arrival)
              case Left(problems) =>
                observations.warning(AcquisitionServices.Text.failed(pick, problems, answers)).map(_ => kept)
          yield next
        }
      )
      .map(rows => AcquisitionSweep.Count.of(rows.filter(_ == Worklist.Arrival.Added)))
  }

  def close(
      run: RunService.Record,
      discovered: AcquisitionSweep.Discovery,
      ranked: AcquisitionSweep.Checked,
      tried: AcquisitionSweep.Tried,
      parked: AcquisitionSweep.Parked,
      queued: AcquisitionSweep.Count,
      writes: RunSteps.Writes,
      observations: RunSteps.Observations
  )(using Creator): Either[Problems, RunJobs.Progress] = writing(run) {
    for
      parameters <- options.read(run.row.params)
      line = AcquisitionServices.Text.closed(run, discovered, ranked, tried, parked, queued, parameters)
      _ <- writes.write(Documents.closed(line))(
        queues
          .addition(
            QueueItem.Addition(
              QueueItem.List.Log,
              QueueItem.Text.lift.carried(line),
              Some(QueueItem.Topic.day(clock)),
              QueueItem.Status.Open,
              None,
              None,
              Some(goalOf(run)),
              Some(QueueItem.Job.lift.carried(AcquisitionServices.Text.job(run)))
            )
          )
          .map(_ => ())
      )(())
      _ <- observations.finished(line, None)
    yield line
  }

  private def queuedDois(run: RunService.Record)(using Granted.LibraryWrite): Either[Problems, Set[Work.Doi]] =
    for
      rows <- worklist.list(Worklist.Scope.All)
      parked <- backlogs.fold[Either[Problems, Set[Work.Doi]]](Right(Set.empty))(_.known(run))
    yield rows.flatMap(row => Work.Doi.within(Work.Written.lift.carried(row.text))).toSet ++ parked

  private def warn(
      observations: RunSteps.Observations,
      warnings: Vector[AcquisitionSweep.Text]
  ): Either[Problems, Unit] =
    warnings.foldLeft[Either[Problems, Unit]](Right(()))((before, warning) =>
      before.flatMap(_ => observations.warning(RunJobs.Warning.lift.carried(warning)))
    )

  private def writing[A](run: RunService.Record)(
      work: Granted.LibraryWrite ?=> Either[Problems, A]
  ): Either[Problems, A] =
    authorizer.lend(Grant.LibraryWrite, run.row.starter.getOrElse(Principal.Anonymous))(work).flatten
  private def goalOf(run: RunService.Record): Goal.Slug = Goal.Slug.lift.carried(run.row.target)

object AcquisitionServices:
  private def missing(problem: Problem): Boolean = problem match
    case Source.Problem.Missing(_) => true
    case _                         => false
  private def offered(row: Candidate, bounds: AcquisitionSweep.Bounds): AcquisitionSweep.Offered =
    AcquisitionSweep.Offered(
      Work.Doi.lift.carried(row.doi),
      Work.Title.lift.carried(row.title),
      row.year,
      AcquisitionSweep.Limit.first(bounds.authors, row.authors).map(Work.Author.lift.carried(_)),
      row.venue.map(Work.Venue.lift.carried(_)),
      row.isOa,
      row.foundBy.headOption.fold(AcquisitionSweep.Text("the candidate search"))(AcquisitionSweep.Text.lift.carried(_)),
      row.abstractText.map(text => Text.abstracted(text, bounds.abstractChars))
    )

  private object Text extends Newtype[String, Pure]:
    def ingested(pick: AcquisitionSweep.Picked): StoredGoal.Notes =
      StoredGoal.Notes.lift.carried(carry(s"ingested by a watcher sweep: ${pick.why.shown}".take(500)))
    def assessment(key: Citekey, problems: Problems, answers: Answers): RunJobs.Warning =
      RunJobs.Warning.lift.carried(
        carry(
          s"assess: [[${key.shown}]] not recorded — ${problems.toVector.map(problem => answers.wire(problem).text.shown).mkString("; ")}"
        )
      )
    def abstracted(summary: Candidate.Abstract, chars: AcquisitionSweep.Limit): AcquisitionSweep.Text =
      AcquisitionSweep.Text.lift.carried(
        carry(AcquisitionSweep.Limit.first(chars, unwrap(lift.carried(summary)).toVector).mkString)
      )
    def watch(watch: Candidate.Watch, problems: NonEmptyVector[AcquisitionIssue]): AcquisitionSweep.Text =
      AcquisitionSweep.Text.lift.carried(
        carry(
          s"candidates: ${watch.key.index.shown} ${watch.key.kind.wire.shown} '${watch.key.subject.shown}' not read — ${problems.toVector.map(_.text.shown).mkString("; ")}"
        )
      )
    def topic(run: RunService.Record): Worklist.Topic =
      Worklist.Topic.lift.carried(carry(s"goal ${run.row.target.shown}"))
    def job(run: RunService.Record): Worklist.Job = Worklist.Job.lift.carried(carry(run.row.id.shown))
    def item(id: Worklist.Id): Subject = Subject.lift.carried(carry(id.shown))
    def failed(pick: AcquisitionSweep.Picked, problems: Problems, answers: Answers): RunJobs.Warning =
      RunJobs.Warning.lift.carried(
        carry(
          s"queue: ${pick.candidate.doi.shown} not queued — ${problems.toVector.map(problem => answers.wire(problem).text.shown).mkString("; ")}"
        )
      )
    def closed(
        run: RunService.Record,
        found: AcquisitionSweep.Discovery,
        ranked: AcquisitionSweep.Checked,
        tried: AcquisitionSweep.Tried,
        parked: AcquisitionSweep.Parked,
        queued: AcquisitionSweep.Count,
        parameters: RunOptions
    ): RunJobs.Progress =
      val skipped = found.skipped
        .sortBy(row => reason(row.reason))
        .map(row => s"${row.count.shown} ${reason(row.reason)}")
        .mkString(", ")
      val exclusions = if skipped.isEmpty then "none left out" else skipped
      val counts = if found.offered.isEmpty then s"nothing new ($exclusions)"
      else
        s"${found.offered.size.toString} new candidate(s), ${ranked.picks.size.toString} picked, " +
          (if AcquisitionSweep.Allowance
               .of(parameters.autoIngest)
               .remaining(Vector.empty[AcquisitionSweep.Ingested]) == AcquisitionSweep.Allowance.Capacity.More
           then
             s"${tried.ingested.size.toString} ingested (legal open access${tried.ingested.map(row => s" [[${source(row.source)}]]").mkString}), "
           else "") +
          (if run.row.specification.manager.nonEmpty && parameters.oaBacklog.contains(RunOptions.Switch.On) then
             s"${parked.waiting.shown} waiting in ingest backlog, ${parked.known.shown} already known, "
           else "") +
          s"${queued.shown} queued for acquisition ($exclusions)"
      RunJobs.Progress.lift.carried(
        carry(
          s"acquisition-sweep goal ${run.row.target.shown}: ${found.loaded.queries.size.toString} query(ies), $counts (agent run ${run.row.id.shown.take(8)})"
        )
      )
    private def source(value: AcquisitionSweep.Ingested.Source): String = value match
      case AcquisitionSweep.Ingested.Source.Stored(key) => key.shown
      case AcquisitionSweep.Ingested.Source.Projected   => "(dry run: not written)"
    private def reason(value: AcquisitionSweep.LeftOut): String = value match
      case AcquisitionSweep.LeftOut.NoDoi         => "no DOI"
      case AcquisitionSweep.LeftOut.Retracted     => "retracted"
      case AcquisitionSweep.LeftOut.InCorpus      => "in the corpus"
      case AcquisitionSweep.LeftOut.AlreadyQueued => "already queued"
      case AcquisitionSweep.LeftOut.OverLimit     => "over the sweep limit"
      case AcquisitionSweep.LeftOut.Known         => "in the corpus or queued"
