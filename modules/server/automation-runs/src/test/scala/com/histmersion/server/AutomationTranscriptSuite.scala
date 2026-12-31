package com.histmersion
package server

import hearth.kindlings.jsoniterjson.Json
import munit.FunSuite

final class AutomationTranscriptSuite extends FunSuite:
  test("the original row masker preserves every frozen row without adding an exemption"):
    AutomationLedger.manifest.answers.filter(_.resource.contains("/runs/")).foreach { answer =>
      AutomationLedger.blocks(DataOracle.resource(answer.resource)).foreach { (heading, block) =>
        val lines = block.linesIterator
          .filter(line => line.nonEmpty && !line.startsWith("=== ") && !line.startsWith("## "))
          .filter(line => line.indexOf(" {") > 0)
          .toVector
        val rows = lines.map { line =>
          val at = line.indexOf(' ')
          AutomationTranscript.Row(line.take(at), DataOracle.json(line.drop(at + 1)))
        }
        assertEquals(
          AutomationTranscript.rendered(rows),
          lines.sorted.mkString("", "\n", if lines.isEmpty then "" else "\n"),
          heading
        )
      }
    }

  test("write sequence numbers and substantive model, usage and prompt fields are retained"):
    val original =
      """{"seq":42,"model":"local:scripted","tokens_in":1500,"prompt_hash":"unchanged","error":"a rejected quote"}"""
    val rendered =
      AutomationTranscript.rendered(Vector(AutomationTranscript.Row("agent_steps", DataOracle.json(original))))
    assert(rendered.contains("\"seq\":42"))
    assert(rendered.contains("\"model\":\"local:scripted\""))
    assert(rendered.contains("\"tokens_in\":1500"))
    assert(rendered.contains("\"prompt_hash\":\"unchanged\""))
    assert(rendered.contains("\"error\":\"a rejected quote\""))

  test("an empty trace message remains different from a null trace message"):
    val empty = AutomationTranscript.Row("agent_messages", Json.obj("content" -> Json.fromString("")))
    val absent = AutomationTranscript.Row("agent_messages", Json.obj("content" -> Json.Null))
    assertNotEquals(AutomationTranscript.rendered(Vector(empty)), AutomationTranscript.rendered(Vector(absent)))
