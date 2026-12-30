package com.histmersion
package util.ocr

import domain.kernel.capability.Io
import domain.kernel.problem.Problems
import util.process.{Argument, ExitCode, Processes, Service, Tool}
import util.runtime.{Scope, Shutdown}
import util.storage.{Directory, Files, Key, Location}

import java.time.Duration
import java.util.concurrent.atomic.{AtomicBoolean, AtomicReference}

import scala.caps.SharedCapability

trait ConverterSupervisor extends SharedCapability:
  def start()(using Scope): Unit

object ConverterSupervisor:
  def none: ConverterSupervisor = Dormant()

  final private class Dormant extends ConverterSupervisor:
    def start()(using Scope): Unit = ()
  def apply(
      processes: Processes,
      launch: Service.Launch,
      logs: Files,
      probe: Probe,
      report: Reporter,
      healthEvery: Duration,
      working: Files,
      shutdown: Shutdown = Shutdown
  ): ConverterSupervisor =
    Implementation(processes, launch, logs = logs, probe, report, healthEvery, working = working, shutdown)

  final private class Implementation(
      processes: Processes,
      launch: Service.Launch,
      logs: Files,
      probe: ConverterSupervisor.Probe,
      report: ConverterSupervisor.Reporter,
      healthEvery: Duration,
      working: Files,
      shutdown: Shutdown
  ) extends ConverterSupervisor:
    def start()(using Scope): Unit =
      val halted = AtomicBoolean(false)
      val _ = Scope.fork(shutdown.releasing(halted.set(true))(run(halted)))
      Scope.every(healthEvery)(report.record(ConverterSupervisor.Event.Health(probe.health)))

    private def run(halted: AtomicBoolean)(using Scope): Unit =
      var backoff = Duration.ofSeconds(1)
      var running = true
      while running do
        if halted.get() then
          report.record(ConverterSupervisor.Event.Halted)
          running = false
        else
          val started = System.nanoTime()
          val finished = working
            .directory(Key.Root) {
              processes.service(
                launch,
                content =>
                  logs
                    .append(Key("converter.log"), content)
                    .left
                    .foreach(problems => report.record(ConverterSupervisor.Event.LogFailed(problems))),
                summon[Directory]
              ) {
                shutdown.releasing(summon[Service].stop()) {
                  report.record(ConverterSupervisor.Event.Started)
                  summon[Service].await()
                }
              }
            }
            .flatMap(identity)
          finished match
            case Left(problems) =>
              report.record(ConverterSupervisor.Event.NotStarted(problems))
              running = false
            case Right(code) =>
              report.record(ConverterSupervisor.Event.Exited(code))
              if !halted.get() then
                if Duration.ofNanos(System.nanoTime() - started).compareTo(Duration.ofSeconds(60)) > 0 then
                  backoff = Duration.ofSeconds(1)
                Scope.sleep(backoff)
                val next = backoff.multipliedBy(2)
                backoff = if next.compareTo(Duration.ofSeconds(60)) > 0 then Duration.ofSeconds(60) else next

  final private class Missing(report: Reporter) extends ConverterSupervisor:
    def start()(using Scope): Unit = report.record(Event.Missing)

  trait Probe extends SharedCapability:
    def health: Either[Problems, Unit]

  final class Latest:
    private val held = AtomicReference[Option[Either[Problems, Unit]]](None)
    def record(result: Either[Problems, Unit]): Unit = held.set(Some(result))
    def health: Option[Either[Problems, Unit]] = held.get()

  trait Reporter extends Io:
    def record(event: Event): Unit

  enum Event:
    case Started
    case Missing
    case Exited(code: ExitCode)
    case Halted
    case NotStarted(problems: Problems)
    case LogFailed(problems: Problems)
    case Health(result: Either[Problems, Unit])

  def create(
      runtime: ConverterRuntime,
      processes: Processes,
      probe: ConverterSupervisor.Probe,
      report: Reporter,
      healthEvery: Duration
  ): Either[Problems, ConverterSupervisor] =
    Files.mount(Location.Converter, runtime.home / Key("converter")) match
      case Left(problems) => Left(problems)
      case Right(install) =>
        Files.mount(Location.Logs, runtime.data / Key("logs")) match
          case Left(problems) => Left(problems)
          case Right(logs)    =>
            if install.executable(Key("python/bin/python3")) then
              val launch = Service.Launch(
                Tool.lift.carried(install.path(Key("python/bin/python3"))),
                Vector(
                  Argument("-m"),
                  Argument("uvicorn"),
                  Argument("app:app"),
                  Argument("--host"),
                  Argument("127.0.0.1"),
                  Argument("--port"),
                  runtime.port
                ),
                Map(
                  Service.Name("DOCLING_ARTIFACTS_PATH") -> Service.Value.lift.carried(install.path(Key("models"))),
                  Service.Name("HF_HUB_OFFLINE") -> Service.Value("1"),
                  Service.Name("HISTMERSION_CONVERTER_PORT") -> Service.Value.lift.carried(runtime.port)
                ),
                runtime.grace,
                runtime.chunk
              )
              Right(
                ConverterSupervisor(
                  processes,
                  launch,
                  logs = logs,
                  probe,
                  report,
                  healthEvery,
                  working = install
                )
              )
            else Right(Missing(report))
