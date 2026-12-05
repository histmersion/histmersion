package com.histmersion.kernel.boundary.faults

import com.histmersion.domain.kernel.problem.Fault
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
      Option(failure.getMessage).map(Fault.Detail.lift.carry)
    )
