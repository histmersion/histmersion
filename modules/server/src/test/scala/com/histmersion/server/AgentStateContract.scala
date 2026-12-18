package com.histmersion
package server

import api.automation.agents.AgentState as WireAgentState
import domain.automation.agents.{AgentStateControllers, AgentStateService, Scratch}
import domain.kernel.problem.Problems
import util.data.exchange.Bundle
import util.nonempty.NonEmptyVector

import munit.FunSuite

abstract class AgentStateContract extends FunSuite:
  protected def withStates[A](use: AgentStateService => A): A

  private def written[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  private def document(asked: WireAgentState.Value): Scratch.Value =
    written(AgentStateControllers.document(asked))

  private def missing(key: Scratch.Key): Problems = NonEmptyVector.one(AgentStateService.Refused.Missing(key))

  test("a document is stored as the database normalises it: keys by length then bytes, the last of a repeated key"):
    withStates { states =>
      val cases = Vector(
        (Scratch.Key("count"), WireAgentState.Value("""{"count":1}"""), Scratch.Value("""{"count": 1}""")),
        (
          Scratch.Key("repeated"),
          WireAgentState.Value("""{"bb":[1,2,{"z":null,"a":true}],"a":"x","bb":false}"""),
          Scratch.Value("""{"a": "x", "bb": false}""")
        ),
        (
          Scratch.Key("numbers"),
          WireAgentState.Value("""[1.50, 1e2, 1.5e1, 1E-2, -0, -0.0, 10]"""),
          Scratch.Value("""[1.50, 100, 15, 0.01, 0, 0.0, 10]""")
        ),
        (
          Scratch.Key("escapes"),
          WireAgentState.Value("\"tab\\tquote\\\" \\u00e9 \\u0001 é\""),
          Scratch.Value("\"tab\\tquote\\\" é \\u0001 é\"")
        ),
        (
          Scratch.Key("key order"),
          WireAgentState.Value("""{"é":1,"z":2,"ab":3}"""),
          Scratch.Value("""{"z": 2, "ab": 3, "é": 1}""")
        ),
        (Scratch.Key("null"), WireAgentState.Value("  null "), Scratch.Value("null")),
        (Scratch.Key("object"), WireAgentState.Value("{}"), Scratch.Value("{}")),
        (Scratch.Key("array"), WireAgentState.Value("[]"), Scratch.Value("[]"))
      )
      cases.foreach { (key, asked, expected) =>
        assertEquals(written(states.put(key, document(asked))).value, expected)
        assertEquals(written(states.found(key)).value, expected)
      }
    }

  test("a key is read, replaced, listed in byte order and deleted once"):
    withStates { states =>
      assertEquals(states.found(Scratch.Key("zz")), Left(missing(Scratch.Key("zz"))))
      val first = written(states.put(Scratch.Key("zz"), document(WireAgentState.Value("""{"n":1}"""))))
      assertEquals(first.updated, Bundle.Time.now(TestComposition.clock))
      val _ = written(states.put(Scratch.Key("Zz"), document(WireAgentState.Value("2"))))
      val _ = written(states.put(Scratch.Key("é"), document(WireAgentState.Value("3"))))
      val replaced = written(states.put(Scratch.Key("zz"), document(WireAgentState.Value("""{"n":2}"""))))
      assertEquals(replaced.value, Scratch.Value("""{"n": 2}"""))
      assertEquals(written(states.listed).map(_.key), Vector(Scratch.Key("Zz"), Scratch.Key("zz"), Scratch.Key("é")))
      assertEquals(written(states.delete(Scratch.Key("zz"))), Scratch.Key("zz"))
      assertEquals(states.delete(Scratch.Key("zz")), Left(missing(Scratch.Key("zz"))))
      assertEquals(written(states.listed).map(_.key), Vector(Scratch.Key("Zz"), Scratch.Key("é")))
    }

  test("text that is not a JSON document is refused"):
    Vector(
      WireAgentState.Value("fixture value"),
      WireAgentState.Value("""{"a":1} x"""),
      WireAgentState.Value("\"\\u0000\""),
      WireAgentState.Value("")
    ).foreach { asked =>
      assertEquals(
        AgentStateControllers.document(asked),
        Left(NonEmptyVector.one(AgentStateControllers.Problem.NotJson(asked)))
      )
    }
