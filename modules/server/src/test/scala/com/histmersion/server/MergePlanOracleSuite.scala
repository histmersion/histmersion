package com.histmersion
package server

import kernel.Newtype
import util.data.exchange.{BundlePlan, MergePlanner}

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class MergePlanOracleSuite extends FunSuite:
  test("the fixture, nothing decided: recorded row decisions and hash") {
    val fixture = MergeOracleFixture()
    val request = fixture.request(fixture.foreign)
    val input = fixture.input(request, incoming = fixture.foreign, here = fixture.local)
    val result = fixture.accepted(MergePlanner.decide(input, request.answers, request.editions))
    val block = DataOracle.resource("merge/plans.txt").split("\n=== ").head
    val expectedRows = block.split("-- rows\n")(1).split("-- needs apply\n")(0).trim
    val actualRows = result.rows
      .map { row =>
        val line = row.line
        s"Row(${line.kind.toString},${line.foreign.toString},${line.uid.toString},${Text.raw(line.label)},${Text.raw(line.foreignRev)},${Text.raw(line.rev)},${row.localRev.map(Text.raw(_)).toString},${row.decision.toString},${line.presence == BundlePlan.Presence.Deleted})"
      }
      .mkString("\n")
    assertEquals(actualRows, expectedRows)
    assertEquals(
      Text.raw(result.hash),
      DataOracle.text(DataOracle.json(block.split("-- plan\n")(1).split("-- rows\n")(0)), "planHash")
    )
  }

  private object Text extends Newtype[String, Pure]:
    def raw[A, C](value: A)(using Newtype.Lift[A, String, C]): String = unwrap(lift.carried(value))
