package com.histmersion.util.process

import com.histmersion.domain.kernel.capability.Io
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.boundary.faults.Faults
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.storage.Content
import java.util.concurrent.atomic.AtomicReference
import scala.jdk.CollectionConverters.*

sealed trait ProcessSession extends Io:
  def tool: Tool
  def run(arguments: Vector[Argument]): Either[Problems, Ran]

object ProcessSession:
  final private[process] class Launching(val tool: Tool) extends ProcessSession:
    private val live = AtomicReference(List.empty[Process])

    def run(arguments: Vector[Argument]): Either[Problems, Ran] =
      started(arguments).flatMap { process =>
        try
          process.getOutputStream.close()
          val output = process.getInputStream.readAllBytes()
          Right(Ran(ExitCode.of(process.waitFor()), Content.of(IArray.unsafeFromArray(output))))
        catch case Faults.Caught(fault) => Left(NonEmptyVector.one(ProcessProblem.Failed(tool, fault)))
        finally
          val _ = live.updateAndGet(_.filterNot(_ eq process))
      }

    private def started(arguments: Vector[Argument]): Either[Problems, Process] =
      try
        val command = (tool.text +: arguments.map(_.text)).asJava
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val _ = live.updateAndGet(process :: _)
        Right(process)
      catch case Faults.Caught(fault) => Left(NonEmptyVector.one(ProcessProblem.NotStarted(tool, fault)))

    private[process] def close(): Unit = live.getAndSet(Nil).foreach { process =>
      val _ = process.destroyForcibly()
    }

  final private[process] class Scripted(val tool: Tool, answer: (Tool, Vector[Argument]) -> Either[Problems, Ran])
      extends ProcessSession:
    def run(arguments: Vector[Argument]): Either[Problems, Ran] = answer(tool, arguments)
