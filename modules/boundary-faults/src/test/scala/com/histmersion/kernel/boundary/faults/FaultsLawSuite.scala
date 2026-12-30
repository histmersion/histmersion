package com.histmersion
package kernel.boundary.faults

import domain.kernel.problem.{Fault, Outcome}

import munit.FunSuite
import org.scalacheck.{Arbitrary, Prop, Test}

import scala.util.control.Exception.allCatch

final class FaultsLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(500), property)
    assert(result.passed, result.status.toString)

  private def detail(fault: Fault): Option[String] = fault.detail.map(Fault.Detail.lift.raw)
  private def failure(fault: Fault): String = Fault.Failure.lift.raw(fault.failure)

  test("a non-fatal failure becomes a Fault naming its class and carrying its message unchanged"):
    holds(Prop.forAll(Arbitrary.arbitrary[String]) { message =>
      IllegalStateException(message) match
        case Faults.Caught(fault) =>
          failure(fault) == "java.lang.IllegalStateException" && detail(fault).contains(message)
        case _ => false
    })

  test("a failure without a message becomes a Fault without a detail"):
    RuntimeException() match
      case Faults.Caught(fault) => assertEquals(detail(fault), None)
      case other                => fail(s"${other.getClass.getName} was not caught")

  test("a fatal failure is not caught: it is never a Fault"):
    List[Throwable](InterruptedException("stop"), StackOverflowError(), LinkageError("link")).foreach {
      case Faults.Caught(fault) => fail(s"${failure(fault)} became a Fault")
      case _                    => ()
    }

  test("at a process edge, a non-fatal failure is reported as a Fault and answered by the report"):
    val answered = Faults.last[Either[String, Int]](Right(Integer.parseInt("forty")))(fault => Left(failure(fault)))
    assertEquals(answered, Left("java.lang.NumberFormatException"))
    assertEquals(Faults.last[Either[String, Int]](Right(40))(fault => Left(failure(fault))), Right(40))

  test("at a process edge, a fatal failure is reported, then thrown on"):
    List[Throwable](StackOverflowError(), LinkageError("link")).foreach { fatal =>
      val reported = Vector.newBuilder[String]
      val thrown = allCatch.either(Faults.last[Unit](throw fatal)(fault => reported += failure(fault)))
      assert(thrown.left.exists(_ eq fatal))
      assertEquals(reported.result(), Vector(fatal.getClass.getName))
    }

  test("at a process edge, an interrupt is reported, then thrown on"):
    val stop = InterruptedException("stop")
    val reported = Vector.newBuilder[String]
    val thrown =
      try
        Faults.last[Unit](throw stop)(fault => reported += failure(fault))
        None
      catch case interrupted: InterruptedException => Some(interrupted)
    assert(thrown.exists(_ eq stop))
    assertEquals(reported.result(), Vector("java.lang.InterruptedException"))

  test("a Fault's outcome is Fault, and a catch through Caught turns a thrown failure into one"):
    val caught =
      try Right(Integer.parseInt("forty"))
      catch case Faults.Caught(fault) => Left(fault)
    caught match
      case Left(fault) =>
        assertEquals(fault.outcome, Outcome.Fault)
        assertEquals(failure(fault), "java.lang.NumberFormatException")
      case Right(number) => fail(s"parsed $number")

  test("a Fault carries the stack of its failure and of every cause, once each, so a log can say where it was met"):
    val root = IllegalArgumentException("root")
    val outer = IllegalStateException("outer", root)
    val _ = root.initCause(outer)
    outer match
      case Faults.Caught(fault) =>
        val lines = Fault.Trace.lift.raw(fault.trace).linesIterator.toVector
        assertEquals(lines.headOption, Some("java.lang.IllegalStateException: outer"))
        assertEquals(
          lines.filter(_.startsWith("Caused by:")),
          Vector("Caused by: java.lang.IllegalArgumentException: root")
        )
        assert(lines.exists(_.contains("FaultsLawSuite")), lines.mkString("\n"))
      case other => fail(s"${other.getClass.getName} was not caught")
