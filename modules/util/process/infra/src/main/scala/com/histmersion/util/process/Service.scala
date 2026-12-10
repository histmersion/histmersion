package com.histmersion.util.process

import com.histmersion.domain.kernel.capability.Io
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.faults.Faults
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.runtime.Scope
import com.histmersion.util.storage.Content
import io.github.iltotore.iron.constraint.any.Pure
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.TimeUnit
import scala.jdk.CollectionConverters.*

sealed trait Service extends Io:
  def await(): ExitCode
  def stop(): Unit

object Service:
  final case class Launch(
      tool: Tool,
      arguments: Vector[Argument],
      environment: Map[Name, Value],
      grace: Run.Grace,
      chunk: Run.Output
  )
  type Name = Name.T
  object Name extends Newtype[String, Pure]:
    extension (name: Name) private[process] def text: String = unwrap(name)
  type Value = Value.T
  object Value extends Newtype[String, Pure]:
    extension (value: Value) private[process] def text: String = unwrap(value)

  private[process] def open[A](launch: Launch, output: Content => Unit, prepare: ProcessBuilder => Unit)(
      work: Service^ ?=> A
  )(using
      Scope
  ): Either[Problems, A] =
    val started = try
      val builder = ProcessBuilder((launch.tool.text +: launch.arguments.map(_.text)).asJava).redirectErrorStream(true)
      prepare(builder)
      launch.environment.foreach((name, value) =>
        val _ = builder.environment().put(name.text, value.text)
      )
      Right(builder.start())
    catch case Faults.Caught(fault) => Left(NonEmptyVector.one(ProcessProblem.NotStarted(launch.tool, fault)))
    started.map { process =>
      val stopping = AtomicBoolean(false)
      val service = Implementation(process, launch.grace, stopping)
      try
        process.getOutputStream.close()
        val reading = Scope.fork(drain(process, output, launch.chunk, stopping))
        val result = try work(using service)
        finally service.stop()
        reading.join()
        result
      finally service.stop()
    }

  private def drain(process: Process, output: Content => Unit, chunk: Run.Output, stopping: AtomicBoolean): Unit =
    val input = process.getInputStream
    val buffer = new Array[Byte](chunk.bytes)
    def read(): Int =
      try input.read(buffer)
      catch case _: IOException if stopping.get() => -1
    try
      var count = read()
      while count >= 0 do
        if count > 0 then output(Content.of(IArray.unsafeFromArray(buffer.take(count))))
        count = read()
    finally input.close()

  final private class Implementation(process: Process, grace: Run.Grace, stopping: AtomicBoolean) extends Service:
    def await(): ExitCode = ExitCode.of(process.waitFor())
    def stop(): Unit =
      stopping.set(true)
      if process.isAlive then
        process.destroy()
        if !process.waitFor(grace.period.toNanos, TimeUnit.NANOSECONDS) then
          val _ = process.destroyForcibly()
          val _ = process.waitFor()

  final class InMemory(exit: ExitCode) extends Service:
    def await(): ExitCode = exit
    def stop(): Unit = ()
