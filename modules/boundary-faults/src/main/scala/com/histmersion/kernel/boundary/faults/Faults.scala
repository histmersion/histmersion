package com.histmersion
package kernel.boundary.faults

import domain.kernel.problem.Fault

import scala.annotation.tailrec
import scala.util.control.NonFatal

object Faults:
  object Caught:
    def unapply(failure: Throwable): Option[Fault] = Option.when(NonFatal(failure))(of(failure))

  object Unlinked:
    def unapply(failure: Throwable): Option[Fault] = failure match
      case linkage: LinkageError => Some(of(linkage))
      case _                     => None

  def last[A](work: => A)(report: Fault => A): A =
    try work
    catch
      case Caught(fault)    => report(fault)
      case fatal: Throwable =>
        val _ = report(of(fatal))
        throw fatal

  private def of(failure: Throwable): Fault =
    Fault(
      Fault.Failure.lift.carry(failure.getClass.getName),
      Option(failure.getMessage).map(Fault.Detail.lift.carry),
      Fault.Trace.lift.carry(trace(failure))
    )

  private def trace(failure: Throwable): String =
    @tailrec def chain(current: Throwable, seen: List[Throwable], lines: Vector[String]): Vector[String] =
      val heading = if seen.isEmpty then current.toString else s"Caused by: ${current.toString}"
      val frames = current.getStackTrace.toVector.map(frame => s"\tat ${frame.toString}")
      val written = lines ++ (heading +: frames)
      Option(current.getCause) match
        case Some(cause) if !(current :: seen).exists(_ eq cause) =>
          chain(cause, current :: seen, written)
        case _ => written
    chain(failure, Nil, Vector.empty).mkString("\n")
