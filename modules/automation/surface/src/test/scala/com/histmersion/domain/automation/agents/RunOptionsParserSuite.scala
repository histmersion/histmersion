package com.histmersion
package domain.automation.agents

import domain.automation.models.{Chain, ModelRef}
import util.jobs.RunJobs

import munit.FunSuite

final class RunOptionsParserSuite extends FunSuite:
  test("an empty parameter object has no overrides, hints or requested corpus effects"):
    val options = RunOptionsParser.read(RunJobs.Document("{}")).fold(problems => fail(problems.toString), identity)
    assertEquals(options.model(AgentRole.Planner), None)
    assertEquals(options.notes, Vector.empty)
    assertEquals(options.fix, None)
    assertEquals(options.autoIngest, None)
    assertEquals(options.oaBacklog, None)
    assertEquals(options.subGoals, None)

  test("all retained parameter fields parse, and the first override for a role takes precedence"):
    val options = RunOptionsParser
      .read(RunJobs.Document("""{
      "fix":false,"rounds":2,"title":"Synthetic title","kind":"overview","query":"tin",
      "topics":["history"],"tags":["tin"],
      "modelFor":[{"role":" PLANNER ","model":"local:first"},{"role":"planner","model":"local:second"}],
      "notes":["  Check the dating  "," ","Use the record"],"chainReview":true,
      "minSources":3,"maxArticles":4,"autoIngest":1,"hint":7,"subGoals":0,"oaBacklog":false
    }"""))
      .fold(problems => fail(problems.toString), identity)
    assertEquals(
      options.model(AgentRole.Planner).map(_.models),
      Some(Vector(ModelRef(ModelRef.Provider("local"), ModelRef.Model("first"))))
    )
    assertEquals(options.model(AgentRole.Extractor), None)
    assertEquals(options.notes, Vector(RunOptions.Text("Check the dating"), RunOptions.Text("Use the record")))
    assertEquals(options.fix, Some(RunOptions.Switch.Off))
    assertEquals(options.chainReview, Some(RunOptions.Switch.On))
    assertEquals(options.autoIngest, Some(RunOptions.Count(1)))
    assertEquals(options.subGoals, Some(RunOptions.Count(0)))
    assertEquals(options.oaBacklog, Some(RunOptions.Switch.Off))
    assertEquals(options.hint, Some(RunOptions.Hint(7L)))

  test("null, unknown keys, malformed values, roles and model references are refused"):
    Vector(
      RunJobs.Document("null"),
      RunJobs.Document("[]"),
      RunJobs.Document("{"),
      RunJobs.Document("""{"subGoals":"three"}"""),
      RunJobs.Document("""{"autoIngest":true}"""),
      RunJobs.Document("""{"unknown":true}"""),
      RunJobs.Document("""{"modelFor":[{"role":"owner","model":"local:first"}]}"""),
      RunJobs.Document("""{"modelFor":[{"role":"planner","model":"incomplete"}]}"""),
      RunJobs.Document("""{"modelFor":[{"role":"planner","model":" "}]}"""),
      RunJobs.Document("""{"modelFor":[{"role":"planner","model":"local:first > local:first"}]}""")
    ).foreach(document => assert(RunOptionsParser.read(document).isLeft, document.toString))

  test("a role override retains the entire ordered chain rather than treating it as one model name"):
    val options = RunOptionsParser
      .read(
        RunJobs.Document(
          """{"modelFor":[{"role":"extractor","model":"claude-code:sonnet > local:qwen > anthropic:sonnet"}]}"""
        )
      )
      .fold(problems => fail(problems.toString), identity)
    val expected = Chain.Spec
      .chain(Chain.Spec("claude-code:sonnet > local:qwen > anthropic:sonnet"))
      .fold(problems => fail(problems.toString), identity)
    assertEquals(options.model(AgentRole.Extractor), Some(expected))
