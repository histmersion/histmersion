package com.histmersion
package server

import api.automation.agents.AgentState as WireAgentState
import config.automation.AgentStateConfig
import domain.automation.agents.{AgentStateControllers, AgentStateService, Scratch}
import domain.kernel.problem.Problems
import kernel.boundary.text.Show.shown
import util.data.exchange.Bundle
import util.nonempty.NonEmptyVector
import util.runtime.Live

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import munit.FunSuite
import org.ekrich.config.ConfigFactory

abstract class AgentStateServiceContract extends FunSuite:
  protected def withStates[A](use: AgentStateService => A): A

  private def written[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  private def document(asked: WireAgentState.Value): Scratch.Value =
    written(AgentStateControllers.document(asked, TestAgentDefaults.scratchLimits))

  private def missing(key: Scratch.Key): Problems = NonEmptyVector.one(AgentStateService.Refused.Missing(key))

  private def refused(problem: AgentStateControllers.Problem): Problems = NonEmptyVector.one(problem)

  private def limits(digits: Int, bytes: Int): Scratch.Limits =
    AgentStateConfig
      .settings(
        ConfigFactory.parseString(s"histmersion.agents.state { number-digits = $digits, max-bytes = $bytes }")
      )
      .fold(refused => fail(refused.getMessage), identity)

  private def sent(text: String): WireAgentState.Value =
    readFromString[WireAgentState.Put](s"""{"value": "$text"}""").value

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

  test("a number of as many digits as the limit allows round-trips written out in full, before and after the point"):
    withStates { states =>
      val cases = Vector(
        (Scratch.Key("big"), WireAgentState.Value("1e999"), "1" + "0" * 999),
        (Scratch.Key("small"), WireAgentState.Value("-1e-999"), "-0." + "0" * 998 + "1"),
        (Scratch.Key("zero"), WireAgentState.Value("0e6000"), "0")
      )
      cases.foreach { (key, asked, expected) =>
        assertEquals(written(states.put(key, document(asked))).value.shown, expected)
        assertEquals(written(states.found(key)).value.shown, expected)
      }
    }

  test("a number with more digits than the limit is refused before it is written out, and nothing is stored"):
    withStates { states =>
      val controllers = AgentStateControllers(states, Live.fixed(TestAgentDefaults.scratchLimits))
      Vector(
        WireAgentState.Value("1e1000"),
        WireAgentState.Value("1e-1000"),
        WireAgentState.Value("[1, {\"n\": 1e6000}]"),
        WireAgentState.Value("-1e-6000"),
        WireAgentState.Value("1234567890123456789e982")
      ).foreach { asked =>
        assertEquals(
          controllers.put(WireAgentState.Key("huge"), WireAgentState.Put(asked)),
          Left(refused(AgentStateControllers.Problem.LongNumber(Scratch.Digits(1000)))),
          asked.shown
        )
      }
      Vector(WireAgentState.Value("1e1000000000"), WireAgentState.Value("[1e-2147483648]")).foreach { asked =>
        assertEquals(
          controllers.put(WireAgentState.Key("huge"), WireAgentState.Put(asked)),
          Left(refused(AgentStateControllers.Problem.NotJson(asked))),
          asked.shown
        )
      }
      assertEquals(
        AgentStateControllers.document(WireAgentState.Value("1e6000"), limits(digits = 6000, bytes = 1048576)),
        Left(refused(AgentStateControllers.Problem.LongNumber(Scratch.Digits(6000))))
      )
      assertEquals(written(states.listed), Vector.empty)
    }

  test("a document larger than the byte limit as sent or as it would be stored is refused, one at the limit kept"):
    withStates { states =>
      val stored = "[" + Vector.fill(40)("1" + "0" * 6000).mkString(", ") + "]"
      val asked = sent("[" + Vector.fill(40)("1e6000").mkString(",") + "]")
      assertEquals(
        written(AgentStateControllers.document(asked, limits(digits = 16383, bytes = stored.length))).shown,
        stored
      )
      val under = limits(digits = 16383, bytes = stored.length - 1)
      assertEquals(
        AgentStateControllers.document(asked, under),
        Left(refused(AgentStateControllers.Problem.TooLarge(under.bytes)))
      )
      val tiny = limits(digits = 1000, bytes = 8)
      assertEquals(
        AgentStateControllers.document(WireAgentState.Value("""  {"a":1}  """), tiny),
        Left(refused(AgentStateControllers.Problem.TooLarge(tiny.bytes)))
      )
      val unicode = WireAgentState.Value("\"éé\"")
      assertEquals(
        written(AgentStateControllers.document(unicode, limits(digits = 1000, bytes = 6))),
        Scratch.Value("\"éé\"")
      )
      val five = limits(digits = 1000, bytes = 5)
      assertEquals(
        AgentStateControllers.document(unicode, five),
        Left(refused(AgentStateControllers.Problem.TooLarge(five.bytes)))
      )
      val controllers = AgentStateControllers(states, Live.fixed(under))
      assertEquals(
        controllers.put(WireAgentState.Key("large"), WireAgentState.Put(asked)),
        Left(refused(AgentStateControllers.Problem.TooLarge(under.bytes)))
      )
      assertEquals(states.found(Scratch.Key("large")), Left(missing(Scratch.Key("large"))))
    }

  test("a key is read, replaced, listed in byte order and deleted once"):
    withStates { states =>
      assertEquals(states.found(Scratch.Key("zz")), Left(missing(Scratch.Key("zz"))))
      val first = written(states.put(Scratch.Key("zz"), document(WireAgentState.Value("""{"n":1}"""))))
      assertEquals(first.updated, Bundle.Time.now(TestDefaults.clock))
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
        AgentStateControllers.document(asked, TestAgentDefaults.scratchLimits),
        Left(NonEmptyVector.one(AgentStateControllers.Problem.NotJson(asked)))
      )
    }
