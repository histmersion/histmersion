package com.histmersion
package util.process

import domain.kernel.capability.Io
import domain.kernel.problem.Problems
import kernel.boundary.faults.Faults
import util.nonempty.NonEmptyVector
import util.runtime.Scope
import util.storage.Content

import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

import scala.jdk.CollectionConverters.*

sealed trait ProcessSession extends Io:
  def tool: Tool
  def run(arguments: Vector[Argument]): Either[Problems, Ran]
  def run(arguments: Vector[Argument], environment: Map[Service.Name, Service.Value]): Either[Problems, Ran]

object ProcessSession:
  final private[process] class Launching(val tool: Tool, bounds: Option[Run.Limits]) extends ProcessSession:
    private val live = AtomicReference(List.empty[Process])

    def run(arguments: Vector[Argument]): Either[Problems, Ran] =
      run(arguments, Map.empty)

    def run(arguments: Vector[Argument], environment: Map[Service.Name, Service.Value]): Either[Problems, Ran] =
      for
        limits <- bounds.toRight(NonEmptyVector.one(ProcessProblem.Unbounded(tool)))
        ran <- launched(arguments, environment, limits)
      yield ran

    private def launched(
        arguments: Vector[Argument],
        environment: Map[Service.Name, Service.Value],
        limits: Run.Limits
    ): Either[Problems, Ran] =
      started(arguments, environment).flatMap { process =>
        try
          process.getOutputStream.close()
          ProcessSession.bounded(tool, process, limits)
        catch case Faults.Caught(fault) => Left(NonEmptyVector.one(ProcessProblem.Failed(tool, fault)))
        finally
          val _ = live.updateAndGet(_.filterNot(_ eq process))
      }

    private def started(
        arguments: Vector[Argument],
        environment: Map[Service.Name, Service.Value]
    ): Either[Problems, Process] =
      try
        val command = (tool.text +: arguments.map(_.text)).asJava
        val builder = ProcessBuilder(command).redirectErrorStream(true)
        environment.foreach((name, value) =>
          val _ = builder.environment().put(name.text, value.text)
        )
        val process = builder.start()
        val _ = live.updateAndGet(process :: _)
        Right(process)
      catch case Faults.Caught(fault) => Left(NonEmptyVector.one(ProcessProblem.NotStarted(tool, fault)))

    private[process] def close(): Unit = live.getAndSet(Nil).foreach { process =>
      val _ = process.destroyForcibly()
    }

  private def bounded(tool: Tool, process: Process, limits: Run.Limits): Either[Problems, Ran] =
    Scope.supervised {
      val reading = Scope.fork(read(process, limits))
      val finished = process.waitFor(limits.time.period.toNanos, TimeUnit.NANOSECONDS)
      if !finished then stop(process, limits.grace)
      val output = reading.join()
      if limits.output.exceededBy(output.toBytes.length) then
        Left(NonEmptyVector.one(ProcessProblem.OutputTooLarge(tool, limits.output)))
      else if !finished then Left(NonEmptyVector.one(ProcessProblem.TimedOut(tool, limits.time)))
      else Right(Ran(ExitCode.of(process.exitValue()), output))
    }

  private def read(process: Process, limits: Run.Limits): Content =
    val output = process.getInputStream.readNBytes(limits.output.bytes + 1)
    if limits.output.exceededBy(output.length) then stop(process, limits.grace)
    Content.from(output.iterator)

  private def stop(process: Process, grace: Run.Grace): Unit =
    process.destroy()
    if !process.waitFor(grace.period.toNanos, TimeUnit.NANOSECONDS) then
      val _ = process.destroyForcibly()
      val _ = process.waitFor()

  final private[process] class Scripted(val tool: Tool, answer: (Tool, Vector[Argument]) -> Either[Problems, Ran])
      extends ProcessSession:
    def run(arguments: Vector[Argument]): Either[Problems, Ran] = answer(tool, arguments)
    def run(arguments: Vector[Argument], environment: Map[Service.Name, Service.Value]): Either[Problems, Ran] =
      val _ = environment
      answer(tool, arguments)
