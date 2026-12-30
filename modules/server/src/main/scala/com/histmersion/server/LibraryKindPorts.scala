package com.histmersion
package server

import domain.automation.agents.RunService
import domain.automation.managers.{Manager, ManagerService}
import domain.automation.subjects.{Autopilot, Goal, SubjectService}
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.acquisition.Recheck
import domain.library.findings.Finding
import domain.library.managers.{EnrichKind, IngestBacklog, WatchBacklog, WatchKind}
import domain.library.sources.SourceService
import domain.library.workflows.{AutoEnrich, EnrichSource}
import domain.research.articles.{ArticleService, CritiqueService, Slug}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.jobs.RunJobs
import util.runtime.Live

import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec

final class LibraryKindPorts(
    sources: SourceService,
    articles: ArticleService,
    subjects: SubjectService,
    runs: Option[RunService],
    managers: Option[ManagerService],
    schedule: Live[Recheck.Schedule],
    parking: Option[WatchBacklog]
) extends EnrichKind.Sources,
      WatchKind.Goals,
      WatchKind.Ingests:
  def backlog(manager: Manager.Id): Either[Problems, Option[WatchKind.Waiting]] =
    parking.fold[Either[Problems, Option[WatchKind.Waiting]]](Right(None))(_.waiting(manager).map(Some(_)))

  def today(manager: Manager.Id, now: Manager.Time): Either[Problems, IngestBacklog.Count] =
    managers.fold[Either[Problems, IngestBacklog.Count]](Right(IngestBacklog.Count.none))(service =>
      LibraryKindPorts.ingested(service, manager, Manager.Time.dayStart(now), None, Vector.empty)
    )

  def sharedLeft(now: Manager.Time): Either[Problems, Option[IngestBacklog.Count]] =
    shared(now).map(_.map(room => IngestBacklog.Count.lift.rewrapped(room.left)))

  def sharedCap(now: Manager.Time): Either[Problems, Option[IngestBacklog.Count]] =
    shared(now).map(_.map(room => IngestBacklog.Count.lift.rewrapped(room.cap)))

  private def shared(now: Manager.Time): Either[Problems, Option[Recheck.Shared]] =
    subjects
      .allowance(Autopilot.Time.lift.rewrapped(now))
      .map(facts => Recheck.shared(facts, schedule.current, Recheck.Count(0)))

  def current(citekey: Citekey): Either[Problems, Option[Citekey]] = sources.current(citekey)

  def enriched(citekey: Citekey): Either[Problems, Option[EnrichKind.Enriched]] =
    rationale(citekey).map(_.map(LibraryKindPorts.Text.enriched))

  private def rationale(citekey: Citekey): Either[Problems, Option[AutoEnrich.Rationale]] =
    for
      source <- sources.get(citekey)
      findings <- sources.findings(source.citekey)
      previous <- runs.fold[Either[Problems, Option[RunService.Record]]](Right(None))(
        _.previous(
          RunJobs.Pipeline.lift.rewrapped(EnrichSource.definition.id),
          RunJobs.Target.lift.carried(source.citekey)
        )
      )
    yield AutoEnrich.enrichedBy(
      AutoEnrich.Facts(
        Finding.Count.of(findings),
        source.notes,
        previous.toVector.map(run => AutoEnrich.PriorRun(run.row.id, run.state, run.row.dry))
      )
    )

  def cited(target: Manager.Item.Target): Either[Problems, Option[Vector[Citekey]]] =
    Slug.parsed(Slug.Asked.lift.carried(target)).toOption match
      case Some(asked) =>
        articles.canonical(asked).flatMap(articles.load).flatMap {
          case Some(article) => CritiqueService.cited(sources, article).map(Some(_))
          case None          => linked(target)
        }
      case None => linked(target)

  private def linked(target: Manager.Item.Target): Either[Problems, Option[Vector[Citekey]]] =
    Goal.Slug.lift.parsed(target).toOption match
      case None       => Right(None)
      case Some(slug) =>
        subjects.goal(slug).flatMap {
          case None       => Right(None)
          case Some(goal) =>
            subjects
              .links(goal.slug)
              .map(links =>
                Some(
                  links
                    .filter(_.kind == Goal.Link.Kind.Source)
                    .sorted(using Goal.Link.listed)
                    .flatMap(link => Citekey.lift.parsed(link.ref).toOption)
                )
              )
        }

  def goal(slug: Goal.Slug): Either[Problems, Option[Goal.Slug]] = subjects.goal(slug).map(_.map(_.slug))

object LibraryKindPorts:
  private def page: Manager.Event.Limit = Manager.Event.Limit(200)

  @tailrec private def ingested(
      service: ManagerService,
      manager: Manager.Id,
      since: Manager.Time,
      before: Option[Manager.Event.Id],
      counted: Vector[Manager.Event]
  ): Either[Problems, IngestBacklog.Count] =
    service.events(manager, before, page) match
      case Left(problems) => Left(problems)
      case Right(events)  =>
        val fresh = events.takeWhile(event => summon[Ordering[Manager.Time]].gteq(event.at, since))
        val spent = counted ++ fresh.filter(_.kind == Manager.Event.Kind.Ingested)
        if fresh.size < events.size || events.isEmpty then Right(IngestBacklog.Count.counting(spent))
        else ingested(service, manager, since, events.lastOption.map(_.id), spent)

  private object Text extends Newtype[String, Pure]:
    def enriched(why: AutoEnrich.Rationale): EnrichKind.Enriched = EnrichKind.Enriched.lift.carried(carry(why match
      case AutoEnrich.Rationale.Findings(count) => s"it has ${count.shown} finding(s)"
      case AutoEnrich.Rationale.Notes           => "it has notes"
      case AutoEnrich.Rationale.RunLive(run)    => s"enrich-source run ${run.id.shown} is ${run.state.wire.shown}"))
