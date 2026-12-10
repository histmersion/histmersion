package com.histmersion.util.basemap

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import com.histmersion.api.basemap.Basemap as WireBasemap
import com.histmersion.api.jobs.JobDetail
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.Problem as KernelProblem
import com.histmersion.kernel.boundary.text.Show.shown
import com.histmersion.util.jobs.{Job, JobService}
import com.histmersion.util.jobs.verified.Stage
import com.histmersion.util.nonempty.NonEmptyVector
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec

import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicReference
import scala.util.Try
import scala.caps.SharedCapability

final class BasemapJobs(basemap: BasemapService, jobs: JobService) extends SharedCapability:
  private val pending = new ConcurrentLinkedQueue[Id[Job]]()
  private val current = new AtomicReference[Option[Basemap.Status.Running]](None)

  def enqueue(job: Id[Job]): Unit =
    pending.add(job)
    ()

  def running: Option[Basemap.Status.Running] = current.get()

  def inFlight: Option[Basemap.Status.Running] =
    current
      .get()
      .orElse(Option(pending.peek()).map(job => Basemap.Status.Running.lifted(s"queued basemap-fetch ${job.shown}")))

  def drain(): Unit =
    def loop(): Unit =
      Option(pending.poll()) match
        case None      => ()
        case Some(job) =>
          run(job)
          loop()
    loop()

  private def run(job: Id[Job]): Unit =
    jobs.transition(job = job, expected = Stage.Queued, to = Stage.Running) match
      case Left(_)        => ()
      case Right(running) =>
        val _ = current.set(Some(Basemap.Status.Running.lifted(s"basemap-fetch ${running.id.shown}")))
        runPlan(running)
        val _ = current.set(None)

  private def runPlan(job: Job): Unit =
    val plan = job.detail
      .flatMap(raw => Try(readFromString[JobDetail](raw.shown)(using detailCodec)).toOption)
      .flatMap(_.basemap)
      .flatMap(raw => Try(readFromString[WireBasemap.FetchPlan](raw.shown)(using planCodec)).toOption)
      .getOrElse(WireBasemap.FetchPlan(layers = Vector.empty, dryRun = WireBasemap.DryRun.Apply, query = None))
    val dryRun =
      if plan.dryRun == WireBasemap.DryRun.DryRun then Basemap.DryRun.DryRun else Basemap.DryRun.Apply

    def loop(
        remaining: Vector[WireBasemap.LayerWire],
        done: Vector[String],
        failed: Vector[(String, KernelProblem)]
    ): Unit =
      remaining.headOption match
        case None       => conclude(job, done, failed)
        case Some(wire) =>
          jobs.find(job = job.id) match
            case Right(currentJob) if Stage.same(one = currentJob.stage, other = Stage.Cancelled) => ()
            case _                                                                                =>
              val layerWire = Basemap.Layer.Wire.lifted(wire.shown)
              val name = Basemap.Layer.Wire.rawOf(layerWire)
              Basemap.Layer.parse(layerWire) match
                case None =>
                  loop(remaining.tail, done, failed :+ (name -> Basemap.unknownLayer(layerWire).head))
                case Some(layer) =>
                  val _ = jobs.progress(job = job.id, note = Job.Progress.lift.carried(Note.lifted(s"fetch $name")))
                  val _ = current.set(Some(Basemap.Status.Running.lifted(s"fetching $name")))
                  val cancellation = new Basemap.Cancellation:
                    def state: Basemap.Cancellation.State =
                      if jobs
                          .find(job.id)
                          .toOption
                          .exists(currentJob => Stage.same(one = currentJob.stage, other = Stage.Cancelled))
                      then Basemap.Cancellation.State.Cancelled
                      else Basemap.Cancellation.State.Active
                  val fetched = plan.query match
                    case None        => basemap.fetchLayer(layer, dryRun, cancellation)
                    case Some(query) =>
                      basemap.plan(BasemapControllers.queryOf(query)).flatMap { sources =>
                        sources
                          .find(_.layer == layer)
                          .toRight(Basemap.unknownLayer(layerWire))
                          .flatMap(source => basemap.fetchSource(source, dryRun, cancellation))
                      }
                  fetched match
                    case Left(problems) =>
                      loop(remaining.tail, done, failed :+ (name -> problems.head))
                    case Right(result) =>
                      val dryNote = if Basemap.LayerFetch.Written.rawOf(result.written) then "" else " (dry run)"
                      val summary =
                        s"$name: ${Basemap.LayerFetch.Bytes.rawOf(result.bytes).toString} bytes" +
                          result.sha256.fold(dryNote)(hash => s", sha256 ${Basemap.Text.rawOf(hash)}$dryNote")
                      loop(remaining.tail, done :+ summary, failed)
    loop(plan.layers, Vector.empty, Vector.empty)

  private def conclude(
      job: Job,
      done: Vector[String],
      failed: Vector[(String, KernelProblem)]
  ): Unit =
    val summary = if done.isEmpty then "nothing to do" else done.mkString("; ")
    if jobs.find(job.id).toOption.exists(currentJob => Stage.same(one = currentJob.stage, other = Stage.Cancelled)) then
      ()
    else if failed.isEmpty then
      val _ = jobs.done(job = job.id, summary = Job.Progress.lift.carried(Note.lifted(summary)))
    else
      NonEmptyVector
        .from(failed.map((name, problem) => entryOf(name, problem)))
        .foreach(entries =>
          val _ = jobs.failed(
            job = job.id,
            summary = Job.Progress.lift.carried(Note.lifted(summary)),
            problems = entries
          )
        )

  private def entryOf(name: String, problem: KernelProblem): Job.Entry =
    Job.Entry(
      group = Job.Entry.Group.lift.carried(Note.lifted("basemap")),
      `case` = Job.Entry.Case.lift.carried(Note.lifted(caseName(problem))),
      text = Job.Entry.Text.lift.carried(Note.lifted(s"$name: ${problem.toString}"))
    )

  private def caseName(problem: KernelProblem): String = problem match
    case Basemap.Problem.Cancelled(_)         => "Cancelled"
    case Basemap.Problem.UnknownLayer(_, _)   => "UnknownLayer"
    case Basemap.Problem.Undownloaded(_, _)   => "Undownloaded"
    case Basemap.Problem.Busy(_)              => "Busy"
    case Basemap.Problem.MissingSource(_)     => "MissingSource"
    case Basemap.Problem.FetchRefused(_, _)   => "FetchRefused"
    case Basemap.Problem.FetchFailed(_, _, _) => "FetchFailed"
    case Basemap.Problem.UnreadablePath(_, _) => "UnreadablePath"
    case Basemap.Problem.Space(_, _, _)       => "Space"
    case _                                    => "Unclassified"

  private def detailCodec: KindlingsJsonValueCodec[JobDetail] = summon[KindlingsJsonValueCodec[JobDetail]]
  private def planCodec: KindlingsJsonValueCodec[WireBasemap.FetchPlan] =
    summon[KindlingsJsonValueCodec[WireBasemap.FetchPlan]]
