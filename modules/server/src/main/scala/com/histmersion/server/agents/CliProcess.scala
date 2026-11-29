package com.histmersion
package server.agents

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.util.concurrent.{ConcurrentLinkedQueue, TimeUnit}
import scala.jdk.CollectionConverters.*
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{atBoundary, movesTo, BoundaryKind, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.FileSystem, "pending G23 (files only through util.storage)")
@tolerated(LintRule.Process, "pending G39 (processes only through util.process)")
@atBoundary(BoundaryKind.Process, "starts a provider CLI as a child process and streams its output")
@movesTo(FeaturePlace.AutomationAgents)
object CliProcess:

  type CannotStartHint = CannotStartHint.T
  object CannotStartHint extends Newtype[String, Pure]
  type RunStdin = RunStdin.T
  @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
  object RunStdin extends Newtype[String, Pure]
  type RunTimeoutSeconds = RunTimeoutSeconds.T
  @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
  object RunTimeoutSeconds extends Newtype[Int, Pure]
  @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
  type RunHint = CannotStartHint
  val RunHint: CannotStartHint.type = CannotStartHint
  type WithDirPrefix = WithDirPrefix.T
  object WithDirPrefix extends Newtype[String, Pure]
  type PrivateFileText = PrivateFileText.T
  object PrivateFileText extends Newtype[String, Pure]

  final case class Run(lines: List[Run.Lines], exit: Run.Exit, stderr: Run.Stderr, stopped: Option[Run.Stopped])

  object Run:
    type Lines = Lines.T
    object Lines extends Newtype[String, Pure]
    type Exit = Exit.T
    object Exit extends Newtype[Int, Pure]
    type Stderr = Stderr.T
    object Stderr extends Newtype[String, Pure]
    type Stopped = Stopped.T
    object Stopped extends Newtype[String, Pure]

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def cannotStart(command: ClaudeCode.Argument, e: java.io.IOException, hint: CannotStartHint): java.io.IOException =
    java.io.IOException(s"cannot run '$command' (${e.getMessage}) — $hint")

  final case class Hooks(register: Process => Unit, unregister: Process => Unit, beat: () => Unit)

  private val hooks = InheritableThreadLocal[Hooks]()

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def withHooks[A](h: Hooks)(f: => A): A =
    val before = hooks.get()
    hooks.set(h)
    try f
    finally hooks.set(before)

  private def current: Option[Hooks] = Option(hooks.get())

  val DrainMillis = 5000L

  private val PollMillis = 250L

  private lazy val groupPrefix: List[String] =
    val setsid = List("/usr/bin/setsid", "/bin/setsid").find(f => Files.isExecutable(Path.of(f)))
    setsid
      .map(List(_))
      .orElse(
        Option.when(Files.isExecutable(Path.of("/usr/bin/perl")))(
          List("/usr/bin/perl", "-e", "setpgrp(0,0); exec { $ARGV[0] } @ARGV; exit 127")
        )
      )
      .getOrElse(Nil)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  private[agents] def resolve(command: ClaudeCode.Argument, path: Option[String], dir: Path): Option[Path] =
    if command.value.contains('/') then Option(dir.resolve(command.value)).filter(Files.isExecutable)
    else
      path.toList
        .flatMap(_.split(java.io.File.pathSeparator).toList)
        .filter(_.nonEmpty)
        .map(d => Path.of(d).resolve(command.value))
        .find(f => Files.isRegularFile(f) && Files.isExecutable(f))

  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  final private class ProcessTree(val p: Process, val grouped: Boolean):
    val seen: java.util.Set[ProcessHandle] = java.util.concurrent.ConcurrentHashMap.newKeySet[ProcessHandle]()

    def look(): Unit =
      try
        p.descendants().forEach { d =>
          val _ = seen.add(d)
        }
      catch case _: RuntimeException => ()
    def kill(): Unit =
      look()
      val all = seen.asScala.toList
      all.foreach { d =>
        val _ = d.destroy()
      }
      if grouped then signalGroup(p.pid, "TERM")
      p.destroy()
      if !p.waitFor(5, TimeUnit.SECONDS) then { val _ = p.destroyForcibly() }
      look()
      if grouped then signalGroup(p.pid, "KILL")
      seen.asScala.filter(_.isAlive).foreach { d =>
        val _ = d.destroyForcibly()
      }

  private def signalGroup(pgid: Long, sig: String): Unit =
    try
      val k = ProcessBuilder("/bin/kill", s"-$sig", "--", s"-$pgid").redirectErrorStream(true).start()
      k.getInputStream.readAllBytes()
      val _ = k.waitFor(2, TimeUnit.SECONDS)
    catch
      case e: InterruptedException => Thread.currentThread().interrupt()
      case _: Exception            => ()

  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def run(
      argv: List[ClaudeCode.Argument],
      dir: Path,
      env: java.util.Map[String, String] => Unit,
      stdin: RunStdin,
      timeoutSeconds: RunTimeoutSeconds,
      hint: RunHint,
      onLine: Run.Lines => Option[Run.Stopped] = _ => None
  ): Run =
    val pb = ProcessBuilder().directory(dir.toFile)
    env(pb.environment())
    val grouped = groupPrefix.nonEmpty && resolve(argv.head, Option(pb.environment().get("PATH")), dir).isDefined
    pb.command((if grouped then groupPrefix ++ argv.map(_.value) else argv.map(_.value)).asJava)
    val p = try pb.start()
    catch case e: java.io.IOException => throw cannotStart(argv.head, e, hint)
    val tree = ProcessTree(p, grouped)
    val h = current
    h.foreach(_.register(p))
    val stdout = ConcurrentLinkedQueue[Run.Lines]()
    val stderr = StringBuilder()
    val stopped =
      java.util.concurrent.atomic.AtomicReference[Option[Run.Stopped]](None)
    val tOut = Thread.ofVirtual().start { () =>
      try
        p.inputReader(StandardCharsets.UTF_8).lines().forEach { l =>
          val _ = stdout.add(Run.Lines(l))
          h.foreach(_.beat())
          if stopped.get().isEmpty then
            onLine(Run.Lines(l)).foreach { why =>
              stopped.set(Some(why))
              tree.kill()
            }
        }
      catch case _: java.io.UncheckedIOException => ()
    }
    val tErr = Thread.ofVirtual().start { () =>
      try
        val s = String(p.getErrorStream.readAllBytes(), StandardCharsets.UTF_8)
        stderr.synchronized { val _ = stderr.append(s.takeRight(4000)) }
      catch case _: java.io.IOException => ()
    }
    val tIn = Thread.ofVirtual().start { () =>
      val w = p.outputWriter(StandardCharsets.UTF_8)
      try w.write(stdin.value)
      catch case _: java.io.IOException => ()
      finally
        try w.close()
        catch case _: java.io.IOException => ()
    }
    try
      val deadline = System.nanoTime() + math.max(1, timeoutSeconds.value).toLong * 1000000000L
      var exited = false
      while !exited do
        tree.look()
        val left = deadline - System.nanoTime()
        if left <= 0 then
          tree.kill()
          throw java.util.concurrent.TimeoutException(
            s"${Path.of(argv.head.value).getFileName} did not finish within $timeoutSeconds s"
          )
        exited = p.waitFor(math.min(PollMillis * 1000000L, left), TimeUnit.NANOSECONDS)
      tOut.join(java.time.Duration.ofMillis(DrainMillis))
      tErr.join(java.time.Duration.ofMillis(500))
      if tOut.isAlive || tErr.isAlive then
        tree.kill()
        tOut.join(java.time.Duration.ofMillis(2000))
        tErr.join(java.time.Duration.ofMillis(500))
      tIn.join(java.time.Duration.ofMillis(500))
      val held =
        Option.when(tOut.isAlive || tErr.isAlive)("(a process it started kept its output open; stopped reading it)")
      val err = stderr.synchronized(stderr.toString).trim
      Run(
        stdout.asScala.toList,
        Run.Exit(p.exitValue()),
        Run.Stderr((err + held.fold("")(m => if err.isEmpty then m else s"\n$m")).trim),
        stopped.get()
      )
    catch
      case e: InterruptedException =>
        tree.kill()
        throw e
    finally
      if p.isAlive || tree.seen.asScala.exists(_.isAlive) then tree.kill()
      else if grouped then signalGroup(p.pid, "KILL")
      h.foreach(_.unregister(p))

  def kill(p: Process): Unit = ProcessTree(p, grouped = false).kill()

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def withDir[A](prefix: WithDirPrefix)(f: Path => A): A =
    val dir = Files.createTempDirectory(prefix.value)
    try f(dir)
    finally
      val files = Files.walk(dir)
      try
        files.sorted(java.util.Comparator.reverseOrder()).forEach { p =>
          val _ = Files.deleteIfExists(p)
        }
      finally files.close()

  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def privateFile(f: Path, text: PrivateFileText): Path =
    Files.writeString(f, text.value, StandardCharsets.UTF_8)
    try {
      val _ = Files.setPosixFilePermissions(f, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"))
    } catch case _: UnsupportedOperationException => ()
    f
