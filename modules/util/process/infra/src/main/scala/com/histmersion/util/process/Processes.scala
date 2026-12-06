package com.histmersion.util.process

import com.histmersion.domain.kernel.capability.Io
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.storage.Content
import com.histmersion.util.runtime.Scope

sealed trait Processes extends Io:
  def session[A](tool: Tool)(work: ProcessSession^ ?=> A): A
  def service[A](launch: Service.Launch, output: Content => Unit)(work: Service^ ?=> A)(using
      Scope
  ): Either[Problems, A]

object Processes:
  def launching(limits: Map[Tool, Run.Limits]): Processes = Launching(limits)

  def scripted(answer: (Tool, Vector[Argument]) -> Either[Problems, Ran]): Processes = Scripted(answer)

  final private class Launching(limits: Map[Tool, Run.Limits]) extends Processes:
    def service[A](launch: Service.Launch, output: Content => Unit)(
        work: Service^ ?=> A
    )(using
        Scope
    ): Either[Problems, A] =
      Service.open(launch, output)(work)

    def session[A](tool: Tool)(work: ProcessSession^ ?=> A): A =
      val session = ProcessSession.Launching(tool, limits.get(tool))
      try work(using session)
      finally session.close()

  final private class Scripted(answer: (Tool, Vector[Argument]) -> Either[Problems, Ran]) extends Processes:
    def service[A](launch: Service.Launch, output: Content => Unit)(
        work: Service^ ?=> A
    )(using Scope): Either[Problems, A] =
      answer(launch.tool, launch.arguments).map { ran =>
        output(ran.output)
        work(using Service.InMemory(ran.exit))
      }

    def session[A](tool: Tool)(work: ProcessSession^ ?=> A): A = work(using ProcessSession.Scripted(tool, answer))
