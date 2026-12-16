package com.histmersion
package server

import api.jobs.JobDetail
import config.plugins.PluginsConfig
import domain.catalogue.gazetteer.{GazetteerAnswers, GazetteerService}
import domain.catalogue.places.refinement.{Service, SiteType}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.text.Show.shown
import plugin.api.{Registry, SiteTypeRefiner, WikidataId}
import util.database.Writes
import util.http.Http
import util.jobs.{Job, JobService}
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector
import util.plugins.{Keyring, PluginSet}
import util.plugins.guard.{GrantedHttp, Guarded}
import util.runtime.Live

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure
import org.ekrich.config.ConfigFactory

import java.util.concurrent.ConcurrentLinkedQueue

import scala.annotation.tailrec

final class RefineSites(
    plugins: Live[PluginSet],
    guarded: Guarded,
    http: Http^,
    sites: Service,
    jobs: JobService,
    batch: GazetteerService.BatchSize
) extends SiteType.Runner:
  private val pending = ConcurrentLinkedQueue[RefineSites.Work]()

  def restored()(using quiet: Writes.Quiet): Either[Problems, Unit] = quiet(pending.clear())

  def start(request: SiteType.Request)(using granted: Granted.CatalogueWrite): Either[Problems, Job] =
    for
      _ <- Either.cond(
        plugins.current.refiners.exists(_.id == Registry.Id("wikidata")),
        (),
        NonEmptyVector.one(SiteType.Problem.Unavailable)
      )
      creator = granted.principal match
        case Principal.Person(_) | Principal.Local => Creator.Manual(Creator.Part.Unrecorded)
        case Principal.Anonymous                   => Creator.Unattributed(Creator.Surface.Internal)
      created <- jobs.create(Job.Kind("site-types"), creator, Some(RefineSites.detail(request)))
    yield
      val _ = pending.add(RefineSites.Work(created.id, request))
      created

  @tailrec final def drain()(using Granted.CatalogueWrite): Unit =
    Option(pending.poll()) match
      case None       => ()
      case Some(work) =>
        jobs.transition(job = work.job, expected = Stage.Queued, to = Stage.Running).foreach { job =>
          run(work.request) match
            case Right(summary) =>
              val _ = jobs.done(job.id, Job.Progress.lift.carried(summary))
            case Left(problems) =>
              val _ =
                jobs.failed(job.id, Job.Progress("site type refinement failed"), GazetteerAnswers.entries(problems))
        }
        drain()

  private def run(request: SiteType.Request)(using Granted.CatalogueWrite): Either[Problems, RefineSites.Summary] =
    if request.apply == SiteType.Apply.DryRun then
      sites.pending(request.refresh).map(pending => RefineSites.Summary.wouldAsk(pending.size))
    else runImport(request)

  private def runImport(request: SiteType.Request)(using
      Granted.CatalogueWrite
  ): Either[Problems, RefineSites.Summary] =
    val generation = plugins.current
    for
      contribution <- generation.refiners
        .find(_.id == Registry.Id("wikidata"))
        .toRight(NonEmptyVector.one(SiteType.Problem.Unavailable))
      info <- generation.plugins
        .find(_.info.id == contribution.plugin)
        .toRight(NonEmptyVector.one(PluginSet.Problem.NotInstalled(contribution.plugin)))
      grants <- PluginsConfig.of(ConfigFactory.empty, Map.empty).grants(info.info, getClass.getClassLoader)
      awaiting <- sites.pending(request.refresh)
      keyring = Keyring(contribution.plugin)
      _ = keyring.settle(generation)
      total <- guarded.refinementHttp(contribution, GrantedHttp(grants, keyring, http)) { client =>
        @tailrec def refine(rest: List[Vector[SiteType.Pending]], count: Int): Either[Problems, Int] = rest match
          case Nil           => Right(count)
          case group :: tail =>
            val requested = group.map(site =>
              SiteTypeRefiner.Site(
                WikidataId.lift.carried(site.item),
                site.imported
                  .filter(_.shown.matches("Q[1-9][0-9]*"))
                  .map(WikidataId.lift.carried(_))
              )
            )
            val outcome = for
              results <- guarded.refine(contribution, requested, client)
              _ <- Either.cond(results.nonEmpty, (), NonEmptyVector.one(SiteType.Problem.MissingAnswers))
              mapped <-
                val parsed: Vector[Either[Problems, SiteType.Result]] = results.flatMap(result =>
                  group.find(_.item.shown == result.item.plain).map { site =>
                    result.kind match
                      case None       => Right(SiteType.Result(site.id, None))
                      case Some(kind) =>
                        SiteType.Kind
                          .parse(SiteType.Kind.Wire.lift.carried(kind.wire))
                          .left
                          .map(NonEmptyVector.one(_))
                          .map(kind => SiteType.Result(site.id, Some(kind)))
                  }
                )
                parsed
                  .collectFirst { case Left(problems) => problems }
                  .toLeft(parsed.collect { case Right(result) => result })
              _ <- sites.setTypes(mapped)
            yield mapped.size
            outcome match
              case Left(problems) => Left(problems)
              case Right(written) => refine(tail, count + written)
        val selected = request.limit.fold(awaiting)(limit => awaiting.take(limit.shown.toInt))
        refine(selected.grouped(batch.shown.toInt).toList, 0)
      }
    yield RefineSites.Summary.asked(total)

object RefineSites:
  private def detail(request: SiteType.Request): Job.Detail =
    val detail = JobDetail(
      about = Some(JobDetail.About.lift.carried(Summary.subject(request))),
      basemap = None,
      eventImport = None,
      eventRederive = None,
      events = None,
      init = None,
      mergeApply = None,
      media = None,
      planHash = None,
      recheck = None,
      skippedPeriodCount = JobDetail.SkippedCount(0),
      skippedPeriods = Vector.empty,
      vacuum = None
    )
    Job.Detail.lift.carried(Summary.json(detail))

  final private case class Work(job: Id[Job], request: SiteType.Request)
  type Summary = Summary.T
  object Summary extends Newtype[String, Pure]:
    def subject(request: SiteType.Request): Summary =
      val suffix = if request.apply == SiteType.Apply.DryRun then " (dry run)" else ""
      carry(s"site types of the Wikidata sites on the map$suffix")

    def json(detail: JobDetail): Summary =
      carry(writeToString(detail)(using summon[KindlingsJsonValueCodec[JobDetail]]))
    def asked(count: Int): Summary = carry(s"$count site(s) asked")
    def wouldAsk(count: Int): Summary = carry(s"$count Wikidata site(s) on the map would be asked about")
