package com.histmersion.util.process

import com.histmersion.domain.kernel.capability.Io
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.storage.{Content, Directory, Root}
import com.histmersion.util.runtime.Scope
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import scala.jdk.OptionConverters.*

sealed trait Processes extends Io:
  def executable: Option[Root]
  def session[A](tool: Tool)(work: ProcessSession^ ?=> A): A
  def service[A](launch: Service.Launch, output: Content => Unit)(work: Service^ ?=> A)(using
      Scope
  ): Either[Problems, A]
  def service[A](launch: Service.Launch, output: Content => Unit, working: Directory^)(work: Service^ ?=> A)(using
      Scope
  ): Either[Problems, A]

object Processes:
  private object PathText extends Newtype[String, Pure]:
    def root(text: String): Root =
      val path: T = carry(text)
      Root.lift.carried(path)
  def launching(limits: Map[Tool, Run.Limits]): Processes = Launching(limits)

  def scripted(answer: (Tool, Vector[Argument]) -> Either[Problems, Ran]): Processes = Scripted(answer)

  final private class Launching(limits: Map[Tool, Run.Limits]) extends Processes:
    def executable: Option[Root] = ProcessHandle.current().info().command().toScala.map(PathText.root)
    def service[A](launch: Service.Launch, output: Content => Unit)(work: Service^ ?=> A)(using
        Scope
    ): Either[Problems, A] =
      Service.open(launch, output, _ => ())(work)

    def service[A](launch: Service.Launch, output: Content => Unit, working: Directory^)(work: Service^ ?=> A)(using
        Scope
    ): Either[Problems, A] =
      Service.open(launch, output, builder => { val _ = builder.directory(working.file) })(work)

    def session[A](tool: Tool)(work: ProcessSession^ ?=> A): A =
      val session = ProcessSession.Launching(tool, limits.get(tool))
      try work(using session)
      finally session.close()

  final private class Scripted(answer: (Tool, Vector[Argument]) -> Either[Problems, Ran]) extends Processes:
    def executable: Option[Root] = None
    def service[A](launch: Service.Launch, output: Content => Unit)(
        work: Service^ ?=> A
    )(using Scope): Either[Problems, A] =
      answer(launch.tool, launch.arguments).map { ran =>
        output(ran.output)
        work(using Service.InMemory(ran.exit))
      }

    def service[A](launch: Service.Launch, output: Content => Unit, working: Directory^)(work: Service^ ?=> A)(using
        Scope
    ): Either[Problems, A] =
      service(launch, output)(work)

    def session[A](tool: Tool)(work: ProcessSession^ ?=> A): A = work(using ProcessSession.Scripted(tool, answer))
