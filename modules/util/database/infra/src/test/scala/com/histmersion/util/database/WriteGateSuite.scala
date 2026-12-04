package com.histmersion.util.database

import com.histmersion.domain.kernel.problem.Problems
import java.time.Duration
import munit.FunSuite

final class WriteGateSuite extends FunSuite:
  private def refusals[A](result: Either[Problems, A]): Vector[DatabaseProblem] =
    result.left.toOption.map(_.toVector).getOrElse(Vector.empty).collect { case problem: DatabaseProblem => problem }

  test("an open gate admits a write and answers its result"):
    assertEquals(WriteGate().admit(7), Right(7))

  test("a quiescing gate refuses new writes, and opens again when the maintenance ends"):
    val gate = WriteGate()
    val inside = gate.quiesce(Duration.ZERO)(gate.admit(1))
    assertEquals(inside.map(refusals), Right(Vector(DatabaseProblem.Quiescing)))
    assertEquals(gate.admit(2), Right(2))

  test("a second maintenance is refused while one runs"):
    val gate = WriteGate()
    val nested = gate.quiesce(Duration.ZERO)(gate.quiesce(Duration.ZERO)(1))
    assertEquals(nested.map(refusals), Right(Vector(DatabaseProblem.Quiescing)))

  test("a maintenance that finds writes in flight past its patience is refused and leaves the gate open"):
    val gate = WriteGate()
    val outcome = gate.admit(refusals(gate.quiesce(Duration.ZERO)(1)))
    val one = Writes.Outstanding.counted(1)
    assertEquals(outcome, Right(Vector(DatabaseProblem.WritesInFlight(one))))
    assert(gate.open)
    assertEquals(gate.admit(3), Right(3))

  test("a failing write still leaves the gate"):
    val gate = WriteGate()
    val _ = intercept[IllegalStateException](gate.admit(throw IllegalStateException("the write failed")))
    assertEquals(gate.quiesce(Duration.ZERO)(4), Right(4))
