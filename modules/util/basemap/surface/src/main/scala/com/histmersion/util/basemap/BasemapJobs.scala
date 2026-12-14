package com.histmersion
package util.basemap

import api.basemap.Basemap as WireBasemap
import api.jobs.JobDetail
import domain.kernel.entity.Id
import domain.kernel.problem.{Problem as KernelProblem, Problems}
import kernel.boundary.text.Show.shown
import util.database.{DatabaseProblem, Writes}
import util.jobs.{Job, JobService}
import util.jobs.Job.{Control, Kinds}
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector
import util.runtime.Scope

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec

import java.time.Duration
import java.util.concurrent.{ConcurrentHashMap, ConcurrentLinkedQueue}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicReference}
import java.util.concurrent.locks.ReentrantLock

import scala.annotation.tailrec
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

  def restored()(using quiet: Writes.Quiet): Either[Problems, Unit] = quiet {
    locked {
      pending.clear()
      current.set(None)
      requested.clear()
      resumable.clear()
    }
  }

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
      .orElse(current.get())

  def drain(): Either[Problems, Unit] =
    val failed = Vector.newBuilder[KernelProblem]
    @tailrec
    def loop(): Unit =
      val next = locked {
        Option(pending.peek()).flatMap { _ =>
          current.set(Some(Basemap.Status.Running("starting a basemap fetch")))
          val claimed = Option(pending.poll())
          if claimed.isEmpty then current.set(None)
          claimed
        }
      }
      next match
        case None      => ()
        case Some(job) =>
          run(job).left.foreach(problems =>
            val _ = failed ++= problems.toVector
          )
          loop()
    if draining.compareAndSet(false, true) then
      try
        loop()
        NonEmptyVector.from(failed.result()).toLeft(())
      finally draining.set(false)
    else Right(())

  private def run(item: Pending): Either[Problems, Unit] =
    try
      val ready = locked {
        val found = item.resumed match
          case None    => jobs.transition(item.job, expected = Stage.Queued, to = Stage.Running)
          case Some(_) => jobs.find(item.job)
        val chosen: Either[Problems, Option[Work]] = found match
          case Right(job) =>
            Right(Option.when(Stage.same(one = job.stage, other = Stage.Running))(item.resumed.getOrElse(workOf(job))))
          case Left(problems) if problems.toVector.forall {
                case Job.Problem.Moved(_) | Job.Problem.Missing(_) => true
                case _                                             => false
              } =>
            Right(None)
          case Left(problems) => Left(problems)
        chosen.foreach(
          _.foreach(work => current.set(Some(Basemap.Status.Running.lifted(s"basemap-fetch ${work.job.id.shown}"))))
        )
        chosen
      }
      ready.flatMap {
        case None       => Right(())
        case Some(work) => runPlan(work)
      }
    finally locked(current.set(None))

  private def workOf(job: Job): Work =
    val plan = job.detail
      .flatMap(raw => Try(readFromString[JobDetail](raw.shown)(using detailCodec)).toOption)
      .flatMap(_.basemap)
      .flatMap(raw => Try(readFromString[WireBasemap.FetchPlan](raw.shown)(using planCodec)).toOption)
      .getOrElse(WireBasemap.FetchPlan(layers = Vector.empty, dryRun = WireBasemap.DryRun.Apply, query = None))
    Work(job, plan, plan.layers, Vector.empty, Vector.empty)

  private def stopped(work: Work): Either[Problems, Boolean] =
    recorded(locked(acknowledge(work)))

  private def acknowledge(work: Work): Either[Problems, Boolean] =
    if Option(requested.get(work.job.id)).contains(Job.Stop.Pause) then preserve(work)
    jobs.find(work.job.id).flatMap { job =>
      if Stage.same(one = job.stage, other = Stage.Cancelled) then Right(rememberStop(work, Job.Stop.Cancel))
      else
        Option(requested.get(work.job.id)) match
          case None                                                                      => Right(false)
          case Some(Job.Stop.Pause) if Stage.same(one = job.stage, other = Stage.Paused) =>
            Right(rememberStop(work, Job.Stop.Pause))
          case Some(stop) =>
            jobs.stop(work.job.id, expected = job.stage, stop).map(_ => rememberStop(work, stop))
    }

  private def rememberStop(work: Work, stop: Job.Stop): Boolean =
    val _ = current.set(None)
    val _ = requested.remove(work.job.id)
    if stop == Job.Stop.Pause then preserve(work)
    else
      val _ = resumable.remove(work.job.id)
    true

  private def preserve(work: Work): Unit =
    val _ = resumable.putIfAbsent(work.job.id, Work(work.job, work.plan, work.plan.layers, Vector.empty, Vector.empty))

  private def recorded[A](write: => Either[Problems, A]): Either[Problems, A] =
    @tailrec def attempt(left: Int): Either[Problems, A] =
      write match
        case Right(value)   => Right(value)
        case Left(problems) =>
          val retry = problems.toVector.exists {
            case DatabaseProblem.Disconnected(_) | DatabaseProblem.Unreachable(_, _) => true
            case _                                                                   => false
          }
          if retry && left > 1 then
            Scope.sleep(Duration.ofSeconds(1L))
            attempt(left - 1)
          else Left(problems)
    attempt(5)

  private def runPlan(work: Work): Either[Problems, Unit] =
    val plan = work.plan
    val job = work.job
    val dryRun =
      if plan.dryRun == WireBasemap.DryRun.DryRun then Basemap.DryRun.DryRun else Basemap.DryRun.Apply

    def loop(work: Work): Either[Problems, Unit] =
      stopped(work).flatMap { halted =>
        if halted then Right(())
        else
          work.remaining.headOption match
            case None =>
              conclude(work)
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
                      stopped(work).flatMap { halted =>
                        if halted then Right(())
                        else
                          loop(Work(job, plan, work.remaining.tail, work.done, work.failed :+ (name -> problems.head)))
                      }
                    case Right(result) =>
                      val dryNote = if Basemap.LayerFetch.Written.rawOf(result.written) then "" else " (dry run)"
                      val summary =
                        s"$name: ${Basemap.LayerFetch.Bytes.rawOf(result.bytes).toString} bytes" +
                          result.sha256.fold(dryNote)(hash => s", sha256 ${Basemap.Text.rawOf(hash)}$dryNote")
                      loop(Work(job, plan, work.remaining.tail, work.done :+ summary, work.failed))
      }
    loop(work)

  private def conclude(work: Work): Either[Problems, Unit] =
    val summary = if work.done.isEmpty then "nothing to do" else work.done.mkString("; ")
    val note = Job.Progress.lift.carried(Note.lifted(summary))
    val entries = NonEmptyVector.from(work.failed.map((name, problem) => entryOf(name, problem)))
    recorded {
      locked {
        acknowledge(work).flatMap { stopped =>
          if stopped then Right(())
          else
            entries
              .fold(jobs.done(job = work.job.id, summary = note))(problems =>
                jobs.failed(job = work.job.id, summary = note, problems = problems)
              )
              .map(_ => ())
        }
      }
    }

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
