package com.histmersion.util.process

import com.histmersion.domain.kernel.capability.Io
import com.histmersion.domain.kernel.problem.Problems

sealed trait Processes extends Io:
  def session[A](tool: Tool)(work: ProcessSession^ ?=> A): A

object Processes:
  def launching: Processes = Launching

  def scripted(answer: (Tool, Vector[Argument]) -> Either[Problems, Ran]): Processes = Scripted(answer)

  private object Launching extends Processes:
    def session[A](tool: Tool)(work: ProcessSession^ ?=> A): A =
      val session = ProcessSession.Launching(tool)
      try work(using session)
      finally session.close()

  final private class Scripted(answer: (Tool, Vector[Argument]) -> Either[Problems, Ran]) extends Processes:
    def session[A](tool: Tool)(work: ProcessSession^ ?=> A): A = work(using ProcessSession.Scripted(tool, answer))
