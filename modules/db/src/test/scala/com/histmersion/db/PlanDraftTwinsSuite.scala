package com.histmersion
package db

import com.histmersion.domain.KernelTransformers
import com.histmersion.domain.automation.agents.Checkpointed
import com.histmersion.domain.research.workflows.ResearchTransformers

class PlanDraftTwinsSuite extends munit.FunSuite:
  private val Year = "\"year\":(-?[0-9]+)".r

  private def fits(line: String): Boolean =
    Year.findAllMatchIn(line).forall(m => m.group(1).toLongOption.exists(y => y.isValidInt))

  private def roundTrips[D](name: String, port: Checkpointed[D]): Int =
    val lines = StoredShapesSuite.read(name).filter(fits)
    lines.zipWithIndex.foreach { (line, i) =>
      port.read(Checkpointed.Json.of(line)) match
        case Right(d) => assertEquals(port.write(d).text, line, s"$name:${i + 1}")
        case Left(e)  => fail(s"$name:${i + 1}: ${e.reason}")
    }
    lines.size

  test("a stored plan reads into the domain plan and is written back byte for byte"):
    assert(roundTrips("approvals-proposal-plan", KernelTransformers.plan) > 0)

  test("a stored draft reads into the domain draft and is written back byte for byte"):
    assertEquals(roundTrips("approvals-proposal-draft", ResearchTransformers.draft), StoredShapesSuite.Samples)
