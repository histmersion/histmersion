package com.histmersion
package domain.automation.models

import util.plugins.guard.HeldHomes
import util.process.{Argument, ExitCode, Processes, ProcessSession, Run, Tool}
import util.runtime.{Live, Scope}
import util.storage.{Files, Key}

import java.time.{Clock, Duration}
import java.util.concurrent.atomic.AtomicReference

final class CodexHome(
    val store: HeldHomes.Home,
    settings: Live[CodexRetention],
    launcher: CodexHome.Launcher,
    clock: Clock,
    reported: CodexRetention.Pass => Unit
):
  private val last = AtomicReference(Option.empty[CodexRetention.Moment])

  def held: HeldHomes = HeldHomes.of(Vector(store))

  def start()(using Scope): Unit = Scope.every(Duration.ofSeconds(1))(tick())

  def tick(): Unit =
    val now = CodexRetention.Moment.now(clock)
    val before = last.get()
    if settings.current.due(before, now) && last.compareAndSet(before, Some(now)) then
      val pass = retain(now)
      pass match
        case CodexRetention.Pass.Skipped(_)    => last.set(before)
        case CodexRetention.Pass.Done(_, _, _) => ()
      reported(pass)

  def retain(now: CodexRetention.Moment): CodexRetention.Pass =
    val policy = settings.current
    Files.existing(store.location, store.root) match
      case Left(_)      => CodexRetention.Pass.Skipped(CodexRetention.Skip.Absent)
      case Right(files) =>
        store
          .exclusively(CodexHome.tidy(files, policy, launcher.launching(Map(policy.sqlite -> policy.limits)), now))
          .getOrElse(CodexRetention.Pass.Skipped(CodexRetention.Skip.Busy))

object CodexHome:
  trait Launcher:
    def launching(limits: Map[Tool, Run.Limits]): Processes

  object Launcher:
    def host: Launcher = new Launcher:
      def launching(limits: Map[Tool, Run.Limits]): Processes = Processes.launching(limits)

  private def tidy(
      files: Files^,
      policy: CodexRetention,
      processes: Processes^,
      now: CodexRetention.Moment
  ): CodexRetention.Pass =
    val listed = CodexRetention.sessionFolders.flatMap(folder => transcripts(files, folder))
    val removed = policy
      .stale(listed, now)
      .map(transcript =>
        files
          .delete(transcript.key)
          .left
          .map(_ => CodexRetention.Failure.Undeleted(transcript.key))
          .map(_ => transcript)
      )
    CodexRetention.sessionFolders.foreach(folder => prune(files, folder))
    val names = files.list(Key.Root).toOption.toVector.flatten.filter(files.plain)
    val vacuums = policy.vacuumed(names).map(name => vacuum(files, policy.sqlite, processes, name))
    CodexRetention.Pass.Done(
      deleted = removed.collect { case Right(transcript) => transcript },
      vacuumed = vacuums.collect { case Right(done) => done },
      failures = removed.collect { case Left(failure) => failure } ++ vacuums.collect { case Left(failure) => failure }
    )

  private def transcripts(files: Files^, folder: Key): Vector[CodexRetention.Transcript] =
    files.list(folder).toOption.toVector.flatten.flatMap { child =>
      if files.plain(child) then
        files
          .stat(child)
          .toOption
          .flatten
          .toVector
          .map(stat =>
            CodexRetention.Transcript(
              child,
              CodexRetention.Bytes.lift.carried(stat.size),
              CodexRetention.Moment.of(Files.Modified.instant(stat.modified))
            )
          )
      else transcripts(files, child)
    }

  private def prune(files: Files^, folder: Key): Unit =
    files.list(folder).toOption.toVector.flatten.filterNot(files.plain).foreach { child =>
      prune(files, child)
      val _ = files.deleteEmpty(child)
    }

  private def size(files: Files^, file: Key): Option[CodexRetention.Bytes] =
    files.stat(file).toOption.flatten.map(stat => CodexRetention.Bytes.lift.carried(stat.size))

  private def vacuum(
      files: Files^,
      sqlite: Tool,
      processes: Processes^,
      file: Key
  ): Either[CodexRetention.Failure, CodexRetention.Vacuumed] =
    val before = size(files, file)
    processes
      .session(sqlite)(
        summon[ProcessSession].run(Vector(Argument.lift.rewrapped(files.path(file)), Argument("VACUUM;")))
      ) match
      case Right(ran) if ran.exit.verdict == ExitCode.Verdict.Zero =>
        before
          .zip(size(files, file))
          .map((was, is) => CodexRetention.Vacuumed(file, before = was, after = is))
          .toRight(CodexRetention.Failure.Unvacuumed(file))
      case Right(_) | Left(_) => Left(CodexRetention.Failure.Unvacuumed(file))
