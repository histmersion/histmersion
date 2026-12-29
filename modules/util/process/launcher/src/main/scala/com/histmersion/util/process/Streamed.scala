package com.histmersion
package util.process

import domain.kernel.problem.Problems
import kernel.{Newtype, Secret}
import kernel.boundary.faults.Faults
import kernel.boundary.process.SecretInput
import util.nonempty.NonEmptyVector
import util.runtime.Scope
import util.storage.{Directory, Files, Key, Location, Root}

import io.github.iltotore.iron.constraint.any.Pure

import java.io.{BufferedReader, IOException, UncheckedIOException}
import java.nio.CharBuffer
import java.nio.charset.StandardCharsets
import java.util.Set as JavaSet
import java.util.concurrent.{ConcurrentHashMap, ConcurrentLinkedQueue, CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicLong, AtomicReference}

import scala.annotation.tailrec
import scala.caps.SharedCapability
import scala.jdk.CollectionConverters.*
import scala.util.control.NonFatal

final case class Streamed[S](
    lines: Vector[Streamed.Line],
    exit: ExitCode,
    diagnostics: Streamed.Diagnostics,
    drained: Streamed.Drained,
    stopped: Option[S]
)

object Streamed:
  final case class Launch(
      tool: Tool,
      arguments: Vector[Argument],
      changes: Vector[Change],
      input: Input,
      closing: Closing,
      limits: Limits,
      hidden: Hidden = Hidden.none
  )

  final case class Hidden(lines: Vector[Secret[Input]], environment: Vector[(Service.Name, Secret[Service.Value])])

  object Hidden:
    def none: Hidden = Hidden(Vector.empty, Vector.empty)

  enum Closing derives CanEqual:
    case AfterInput, AtEnd

  enum Change derives CanEqual:
    case Put(name: Service.Name, value: Service.Value)
    case Remove(name: Service.Name)
    case Keep(name: Service.Name)

  final case class Limits(
      time: Run.Time,
      output: Run.Output,
      diagnostics: Run.Output,
      drain: Run.Grace,
      grace: Run.Grace
  ) derives CanEqual

  type Line = Line.T
  object Line extends Newtype[String, Pure]:
    private[process] def of(text: String): Line = carry(text)

  type Input = Input.T
  object Input extends Newtype[String, Pure]:
    extension (input: Input) private[process] def text: String = unwrap(input)

  type Diagnostics = Diagnostics.T
  object Diagnostics extends Newtype[String, Pure]:
    private[process] def of(text: String): Diagnostics = carry(text)

  enum Drained derives CanEqual:
    case Completely, Abandoned

  private def pollMillis: Long = 250L
  private def diagnosticsDrainMillis: Long = 500L
  private def signalSeconds: Long = 2L

  trait Watch[S] extends SharedCapability:
    def seen(line: Line): Option[S]
    def progress(): Unit = ()

  object Watch:
    def none[S]: Watch[S] = (_: Line) => None

  private[process] def run[S](launch: Launch, working: Directory^, watch: Watch[S]^): Either[Problems, Streamed[S]] =
    started(launch, working).flatMap { (process, grouped) =>
      val tree = Tree(process, grouped, launch.limits.grace)
      try followed(launch, process, tree, watch)
      catch
        case interrupted: InterruptedException =>
          tree.kill()
          throw interrupted
      finally tree.release()
    }

  private def started(launch: Launch, working: Directory^): Either[Problems, (Process, Boolean)] =
    try
      val builder = ProcessBuilder().directory(working.file)
      val environment = builder.environment()
      Service.narrowed(environment, launch.changes.collect { case Change.Keep(name) => name })
      launch.changes.foreach {
        case Change.Put(name, value) =>
          val _ = environment.put(name.text, value.text)
        case Change.Remove(name) =>
          val _ = environment.remove(name.text)
        case Change.Keep(_) => ()
      }
      launch.hidden.environment.foreach((name, value) =>
        val _ = environment.put(name.text, SecretInput.revealed(value))
      )
      val command = launch.tool.text +: launch.arguments.map(_.text)
      val prefix =
        if resolvable(launch.tool, Option(environment.get("PATH"))) then groupPrefix else Vector.empty
      val _ = builder.command((prefix ++ command).asJava)
      Right((builder.start(), prefix.nonEmpty))
    catch case Faults.Caught(fault) => Left(NonEmptyVector.one(ProcessProblem.NotStarted(launch.tool, fault)))

  private object Program extends Newtype[String, Pure]:
    def folder(text: String): Root = Root.lift.carried(carry(text))
    def named(text: String): Option[Key] = Key.lift.parsed(carry(text)).toOption

  private def groupPrefix: Vector[String] =
    Vector("/usr/bin", "/bin").find(folder => executable(Program.folder(folder), Key("setsid"))) match
      case Some(folder) => Vector(s"$folder/setsid")
      case None         =>
        if executable(Program.folder("/usr/bin"), Key("perl")) then
          Vector("/usr/bin/perl", "-e", "setpgrp(0,0); exec { $ARGV[0] } @ARGV; exit 127")
        else Vector.empty

  private def executable(folder: Root, name: Key): Boolean =
    Files.existing(Location.Executables, folder).exists(_.executable(name))

  private def resolvable(tool: Tool, path: Option[String]): Boolean =
    val text = tool.text
    val slash = text.lastIndexOf('/')
    if slash > 0 then Program.named(text.substring(slash + 1)).exists(executable(Program.folder(text.take(slash)), _))
    else if slash == 0 then false
    else Program.named(text).exists(name => Root.searchPath(path).exists(executable(_, name)))

  private def followed[S](
      launch: Launch,
      process: Process,
      tree: Tree,
      watch: Watch[S]^
  ): Either[Problems, Streamed[S]] =
    val limits = launch.limits
    val lines = ConcurrentLinkedQueue[Line]()
    val read = AtomicLong(0L)
    val overflowed = AtomicBoolean(false)
    val stopped = AtomicReference[Option[S]](None)
    val diagnostics = AtomicReference("")
    val outputDone = CountDownLatch(1)
    val diagnosticsDone = CountDownLatch(1)
    Scope.supervisedWith(watch) {
      try
        val _ = Scope.fork {
          try
            val reader = BufferedReader(process.inputReader(StandardCharsets.UTF_8))
            var line = reader.readLine()
            while line != null do
              watch.progress()
              val text: String = line
              if !overflowed.get() then
                if read.addAndGet(text.length + 1L) > limits.output.bytes.toLong then
                  overflowed.set(true)
                  tree.kill()
                else
                  val _ = lines.add(Line.of(text))
                  if stopped.get().isEmpty then
                    watch.seen(Line.of(text)).foreach { why =>
                      stopped.set(Some(why))
                      tree.kill()
                    }
              line = reader.readLine()
          catch
            case _: IOException          => ()
            case _: UncheckedIOException => ()
          finally outputDone.countDown()
        }
        val _ = Scope.fork {
          try
            val reader = process.errorReader(StandardCharsets.UTF_8)
            val buffer = CharBuffer.allocate(limits.diagnostics.bytes.max(1))
            var count = reader.read(buffer)
            while count >= 0 do
              if count > 0 then
                val _ = buffer.flip()
                val chunk = buffer.toString
                val _ = buffer.clear()
                val _ = diagnostics.updateAndGet(before => (before + chunk).takeRight(limits.diagnostics.bytes))
              count = reader.read(buffer)
          catch case _: IOException => ()
          finally diagnosticsDone.countDown()
        }
        val _ = Scope.fork {
          val writer = process.outputWriter(StandardCharsets.UTF_8)
          try
            launch.hidden.lines.foreach(line => writer.write(SecretInput.revealed(line) + "\n"))
            writer.write(launch.input.text)
            writer.flush()
            if launch.closing == Closing.AtEnd then heldOpen(process, outputDone)
          catch case _: IOException => ()
          finally
            try writer.close()
            catch case _: IOException => ()
        }
        if !awaited(process, tree, limits.time) then
          tree.kill()
          Left(NonEmptyVector.one(ProcessProblem.TimedOut(launch.tool, limits.time)))
        else
          val drained =
            drainedOf(tree, outputDone = outputDone, diagnosticsDone = diagnosticsDone, drain = limits.drain)
          if overflowed.get() then Left(NonEmptyVector.one(ProcessProblem.OutputTooLarge(launch.tool, limits.output)))
          else
            Right(
              Streamed(
                lines.asScala.toVector,
                ExitCode.of(process.exitValue()),
                Diagnostics.of(diagnostics.get().trim),
                drained,
                stopped.get()
              )
            )
      catch
        case interrupted: InterruptedException =>
          tree.kill()
          throw interrupted
        case NonFatal(failure) =>
          tree.kill()
          throw failure
    }

  @tailrec private def heldOpen(process: Process, outputDone: CountDownLatch): Unit =
    if process.isAlive && !outputDone.await(pollMillis, TimeUnit.MILLISECONDS) then heldOpen(process, outputDone)

  private def awaited(process: Process, tree: Tree, time: Run.Time): Boolean =
    val deadline = System.nanoTime() + time.period.toNanos
    var exited = false
    var left = deadline - System.nanoTime()
    while !exited && left > 0L do
      tree.look()
      exited = process.waitFor(Math.min(TimeUnit.MILLISECONDS.toNanos(pollMillis), left), TimeUnit.NANOSECONDS)
      left = deadline - System.nanoTime()
    exited

  private def drainedOf(
      tree: Tree,
      outputDone: CountDownLatch,
      diagnosticsDone: CountDownLatch,
      drain: Run.Grace
  ): Drained =
    val output = outputDone.await(drain.period.toMillis, TimeUnit.MILLISECONDS)
    val errors = diagnosticsDone.await(diagnosticsDrainMillis, TimeUnit.MILLISECONDS)
    if output && errors then Drained.Completely
    else
      tree.kill()
      val _ = outputDone.await(drain.period.toMillis, TimeUnit.MILLISECONDS)
      val _ = diagnosticsDone.await(diagnosticsDrainMillis, TimeUnit.MILLISECONDS)
      Drained.Abandoned

  final private class Tree(process: Process, grouped: Boolean, grace: Run.Grace):
    private val seen: JavaSet[ProcessHandle] = ConcurrentHashMap.newKeySet[ProcessHandle]()

    def look(): Unit =
      try
        process.descendants().forEach { descendant =>
          val _ = seen.add(descendant)
        }
      catch case _: RuntimeException => ()

    def kill(): Unit =
      look()
      seen.asScala.toVector.foreach { descendant =>
        val _ = descendant.destroy()
      }
      if grouped then signal("TERM")
      process.destroy()
      if !process.waitFor(grace.period.toMillis, TimeUnit.MILLISECONDS) then
        val _ = process.destroyForcibly()
      look()
      if grouped then signal("KILL")
      seen.asScala.filter(_.isAlive).foreach { descendant =>
        val _ = descendant.destroyForcibly()
      }

    def release(): Unit =
      if process.isAlive || seen.asScala.exists(_.isAlive) then kill()
      else if grouped then signal("KILL")

    private def signal(name: String): Unit =
      try
        val killing =
          ProcessBuilder("/bin/kill", s"-$name", "--", s"-${process.pid}").redirectErrorStream(true).start()
        val _ = killing.getInputStream.readAllBytes()
        val _ = killing.waitFor(signalSeconds, TimeUnit.SECONDS)
      catch case Faults.Caught(_) => ()
