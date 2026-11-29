package com.histmersion
package plugins.vaults
import com.histmersion.util.problem.{External, Problem}

import com.histmersion.plugin.EnvVar

import java.io.{InputStream, IOException}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.util.concurrent.{CompletableFuture, TimeUnit}
import scala.concurrent.duration.FiniteDuration
import scala.jdk.CollectionConverters.*
import scala.util.Try
import io.github.iltotore.iron.constraint.any.{Not, Pure}
import io.github.iltotore.iron.constraint.collection.MinLength
import io.github.iltotore.iron.constraint.string.StartWith
import com.histmersion.plugin.Processes
import com.histmersion.plugin.Plugin
import com.histmersion.plugin.LocalFiles
import com.histmersion.lint.{atBoundary, BoundaryKind}
import com.histmersion.lint.{tolerated, LintRule}

@atBoundary(BoundaryKind.Process, "runs a vault's command-line tool with a time limit and captures its output")
object Subprocess:
  type Plain = Plain.T
  object Plain extends Newtype[String, Pure]
  type Text = Text.T
  object Text extends Newtype[String, Pure]
  type Tool = Tool.T
  object Tool extends Newtype[String, Pure]

  type Value = Value.T
  object Value extends Newtype[String, Pure]

  type Result = Processes.Result
  val Result = Processes.Result

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def locate(tool: Tool, path: Option[EnvVar.Value])(using
      files: LocalFiles
  ): Either[Problem, Vaults.Path] =
    val t = Option((tool).value).getOrElse("").trim
    def runnable(p: Path) =
      files.isFile(p) && files.isExecutable(p)
    if t.isEmpty then Left(Problem.Invalid.Missing.here(Problem.Field("cli")))
    else if t.contains('/') then
      val p = Path.of(t)
      if runnable(p) then Right(Vaults.Path(p.toString))
      else Left(Problem.Io.Wrong(Problem.Io.Path(s"$t"), Problem.Io.Kind.Executable))
    else
      path.toList
        .flatMap((_).value.split(java.io.File.pathSeparatorChar).toList)
        .filter(_.nonEmpty)
        .map(d => Path.of(d, t))
        .find(runnable)
        .map(p => Vaults.Path(p.toString))
        .toRight(Problem.Io.Wrong(Problem.Io.Path(s"$t"), Problem.Io.Kind.OnPath))

  def run(
      argv: List[Processes.RunArgv],
      env: Map[EnvVar.Name, EnvVar.Value],
      stdin: Option[Processes.RunStdin],
      timeout: FiniteDuration
  )(using processes: Processes): Either[Problem, Result] =
    processes.run(argv, env, stdin, timeout)

  type Session = Processes.Session

  object Session:
    def start(argv: List[Processes.StartArgv], env: Map[EnvVar.Name, EnvVar.Value])(using
        processes: Processes
    ): Either[Problem, Session] =
      processes.start(argv, env)

  extension (exit: Result.Exit)
    @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
    def code: Problem.Io.ExitCode = Problem.Io.ExitCode(exit.value)

  extension (err: Result.Err)
    @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
    def firstLine: External.Stderr =
      External.Stderr.tail(s"$err".linesIterator.map(_.trim).find(_.nonEmpty).map(_.take(200)).getOrElse("no message"))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def value(out: Result.Out): Value = Value(out.value.stripSuffix("\n").stripSuffix("\r"))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def plain(what: Vaults.Operation, s: Text): Either[Problem, Plain] =
    Argument
      .checked((s).value)
      .map(a => Plain(s"$a"))
      .left
      .map(refused => Problem.Invalid.malformed(refused).within(Problem.Field(s"$what")))

  type Argument = Argument.T
  object Argument extends Newtype[String, MinLength[1] & Not[StartWith["-"]]]
