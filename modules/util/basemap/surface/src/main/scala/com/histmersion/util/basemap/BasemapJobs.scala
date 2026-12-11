package com.histmersion.util.basemap

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import com.histmersion.api.basemap.Basemap as WireBasemap
import com.histmersion.api.jobs.JobDetail
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.{Problem as KernelProblem, Problems}
import com.histmersion.kernel.boundary.text.Show.shown
import com.histmersion.util.jobs.{Job, JobService}
import com.histmersion.util.jobs.Job.{Control, Kinds}
import com.histmersion.util.jobs.verified.Stage
import com.histmersion.util.nonempty.NonEmptyVector
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec

import java.util.concurrent.{ConcurrentHashMap, ConcurrentLinkedQueue}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicReference}
import java.util.concurrent.locks.ReentrantLock
import scala.util.Try

final class BasemapJobs(basemap: BasemapService, jobs: JobService) extends Control:
  final private case class Work(
      job: Job,
      plan: WireBasemap.FetchPlan,
      remaining: Vector[WireBasemap.LayerWire],
      done: Vector[String],
      failed: Vector[(String, KernelProblem)]
  )
  final private case class Pending(job: Id[Job], resumed: Option[Work])
  private val pending = new ConcurrentLinkedQueue[Pending]()
  private val current = new AtomicReference[Option[Basemap.Status.Running]](None)
  private val draining = AtomicBoolean(false)
  private val lifecycle = ReentrantLock()
  private val requested = ConcurrentHashMap[Id[Job], Job.Stop]()
  private val resumable = ConcurrentHashMap[Id[Job], Work]()

  def definition: Kinds.Entry = Basemap.jobKind

  private def locked[A](body: => A): A =
    lifecycle.lock()
    try body
    finally lifecycle.unlock()

  def control(job: Job, action: Control.Action): Either[Problems, Job] =
    locked {
      jobs.find(job.id).flatMap { fresh =>
        def refused(reason: Control.Refusal) =
          Left(NonEmptyVector.one(Control.Problem.Refused(fresh.id, action, reason)))
        if fresh.kind != definition.kind then refused(Control.Refusal.NotStoppable)
        else if Stage.isTerminal(fresh.stage) then refused(Control.Refusal.Ended)
        else
          (action, fresh.stage) match
            case (Control.Action.Pause, Stage.Running) =>
              if Option(requested.get(fresh.id)).contains(Job.Stop.Cancel) then refused(Control.Refusal.Stopping)
              else
                val _ = requested.put(fresh.id, Job.Stop.Pause)
                Right(fresh)
            case (Control.Action.Pause, Stage.Paused)  => refused(Control.Refusal.AlreadyPaused)
            case (Control.Action.Pause, _)             => refused(Control.Refusal.NotStarted)
            case (Control.Action.Resume, Stage.Paused) =>
              Option(resumable.get(fresh.id)) match
                case None                          => refused(Control.Refusal.PausedBeforeRestart)
                case Some(_) if inFlight.isDefined => refused(Control.Refusal.Busy)
                case Some(work)                    =>
                  val _ = current.set(Some(Basemap.Status.Running("resuming a basemap fetch")))
                  try
                    jobs.transition(fresh.id, expected = Stage.Paused, to = Stage.Running).map { resumed =>
                      val _ = resumable.remove(fresh.id)
                      val _ = requested.remove(fresh.id)
                      val _ = pending.add(Pending(fresh.id, Some(work)))
                      resumed
                    }
                  finally current.set(None)
            case (Control.Action.Resume, _)             => refused(Control.Refusal.NotPaused)
            case (Control.Action.Cancel, Stage.Running) =>
              val _ = requested.put(fresh.id, Job.Stop.Cancel)
              Right(fresh)
            case (Control.Action.Cancel, _) =>
              jobs.stop(fresh.id, expected = fresh.stage, Job.Stop.Cancel).map { cancelled =>
                val _ = resumable.remove(fresh.id)
                val _ = requested.remove(fresh.id)
                val _ = pending.removeIf(item => item.job == fresh.id)
                cancelled
              }
      }
    }

  def start(create: => Either[Problems, Job]): Either[Problems, Job] = locked {
    if inFlight.isDefined then
      Left(NonEmptyVector.one(Basemap.Problem.Busy(Basemap.Text("a basemap fetch is already running"))))
    else
      val _ = current.set(Some(Basemap.Status.Running("preparing a basemap fetch")))
      try
        create.map { job =>
          val _ = pending.add(Pending(job.id, None))
          job
        }
      finally current.set(None)
  }

  def running: Option[Basemap.Status.Running] = current.get()

  def inFlight: Option[Basemap.Status.Running] =
    current
      .get()
      .orElse(
        Option(pending.peek()).map(item => Basemap.Status.Running.lifted(s"queued basemap-fetch ${item.job.shown}"))
      )

  def drain(): Unit =
    def loop(): Unit =
      Option(pending.poll()) match
        case None      => ()
        case Some(job) =>
          run(job)
          loop()
    if draining.compareAndSet(false, true) then
      try loop()
      finally draining.set(false)

  private def run(item: Pending): Unit =
    val ready = locked {
      val chosen = item.resumed match
        case None       => jobs.transition(item.job, expected = Stage.Queued, to = Stage.Running).toOption.map(workOf)
        case Some(work) =>
          jobs.find(item.job).toOption.filter(job => Stage.same(one = job.stage, other = Stage.Running)).map(_ => work)
      chosen.foreach(work => current.set(Some(Basemap.Status.Running.lifted(s"basemap-fetch ${work.job.id.shown}"))))
      chosen
    }
    ready.foreach { work =>
      try runPlan(work)
      finally locked(current.set(None))
    }

  private def workOf(job: Job): Work =
    val plan = job.detail
      .flatMap(raw => Try(readFromString[JobDetail](raw.shown)(using detailCodec)).toOption)
      .flatMap(_.basemap)
      .flatMap(raw => Try(readFromString[WireBasemap.FetchPlan](raw.shown)(using planCodec)).toOption)
      .getOrElse(WireBasemap.FetchPlan(layers = Vector.empty, dryRun = WireBasemap.DryRun.Apply, query = None))
    Work(job, plan, plan.layers, Vector.empty, Vector.empty)

  private def stopped(work: Work): Boolean = locked {
    jobs.find(work.job.id).toOption match
      case Some(job) if Stage.same(one = job.stage, other = Stage.Cancelled) =>
        val _ = requested.remove(job.id)
        val _ = resumable.remove(job.id)
        true
      case _ =>
        Option(requested.get(work.job.id)) match
          case None       => false
          case Some(stop) =>
            jobs.stop(work.job.id, expected = Stage.Running, stop).foreach { job =>
              val _ = current.set(None)
              val _ = requested.remove(job.id)
              if stop == Job.Stop.Pause then
                val _ = resumable.put(job.id, Work(work.job, work.plan, work.plan.layers, Vector.empty, Vector.empty))
              else
                val _ = resumable.remove(job.id)
            }
            true
  }

  private def runPlan(work: Work): Unit =
    val plan = work.plan
    val job = work.job
    val dryRun =
      if plan.dryRun == WireBasemap.DryRun.DryRun then Basemap.DryRun.DryRun else Basemap.DryRun.Apply

    def loop(work: Work): Unit =
      if !stopped(work) then
        work.remaining.headOption match
          case None =>
            locked {
              if !stopped(work) then conclude(job, work.done, work.failed)
            }
          case Some(wire) =>
            val layerWire = Basemap.Layer.Wire.lifted(wire.shown)
            val name = Basemap.Layer.Wire.rawOf(layerWire)
            Basemap.Layer.parse(layerWire) match
              case None =>
                loop(
                  Work(
                    job,
                    plan,
                    work.remaining.tail,
                    work.done,
                    work.failed :+ (name -> Basemap.unknownLayer(layerWire).head)
                  )
                )
              case Some(layer) =>
                val _ = jobs.progress(job = job.id, note = Job.Progress.lift.carried(Note.lifted(s"fetch $name")))
                val _ = current.set(Some(Basemap.Status.Running.lifted(s"fetching $name")))
                val cancellation = new Basemap.Cancellation:
                  def state: Basemap.Cancellation.State =
                    if requested.containsKey(job.id) || jobs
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
                    if !stopped(work) then
                      loop(Work(job, plan, work.remaining.tail, work.done, work.failed :+ (name -> problems.head)))
                  case Right(result) =>
                    val dryNote = if Basemap.LayerFetch.Written.rawOf(result.written) then "" else " (dry run)"
                    val summary =
                      s"$name: ${Basemap.LayerFetch.Bytes.rawOf(result.bytes).toString} bytes" +
                        result.sha256.fold(dryNote)(hash => s", sha256 ${Basemap.Text.rawOf(hash)}$dryNote")
                    loop(Work(job, plan, work.remaining.tail, work.done :+ summary, work.failed))
    loop(work)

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
