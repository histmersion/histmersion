package com.histmersion
package domain.automation.agents

import api.automation.agents.RunInfo
import domain.automation.models.{Chain, ModelRef}
import util.jobs.RunJobs

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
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

  test("public options replace their baseline fields, normalize text and retain internal parameters"):
    val asked = readFromString[RunInfo.Start]("""{
      "pipeline":"enrich-source","target":"fixture","fix":false,"rounds":3,
      "title":"  New title  ","kind":" OVERVIEW ","query":"  new query  ",
      "topics":[" history ","","history"],"tags":[" tin ","tin"],
      "modelFor":[{"role":" EXTRACTOR ","model":"local:first > local:second"}]
    }""")
    val written = RunOptionsParser
      .started(
        asked,
        RunJobs.Document("""{"title":"Old title","rounds":1,"hint":7,"notes":["retained"]}""")
      )
      .fold(problems => fail(problems.toString), identity)
    val parsed = RunOptionsParser.read(written).fold(problems => fail(problems.toString), identity)
    assertEquals(parsed.fix, Some(RunOptions.Switch.Off))
    assertEquals(parsed.rounds, Some(RunOptions.Count(3)))
    assertEquals(parsed.title, Some(RunOptions.Text("New title")))
    assertEquals(parsed.kind, Some(RunOptions.Text("overview")))
    assertEquals(parsed.query, Some(RunOptions.Text("new query")))
    assertEquals(parsed.topics, Some(Vector(RunOptions.Text("history"))))
    assertEquals(parsed.tags, Some(Vector(RunOptions.Text("tin"))))
    assertEquals(parsed.hint, Some(RunOptions.Hint(7L)))
    assertEquals(parsed.notes, Vector(RunOptions.Text("retained")))
    assertEquals(parsed.model(AgentRole.Extractor).map(_.models.size), Some(2))

  test("public model overrides reject repeated normalized roles and malformed chains"):
    val repeated = readFromString[RunInfo.Start]("""{
      "pipeline":"enrich-source","target":"fixture","modelFor":[
        {"role":" EXTRACTOR ","model":"local:first"},{"role":"extractor","model":"local:second"}]
    }""")
    assertEquals(
      RunOptionsParser.started(repeated, RunJobs.Document("{}")).left.map(_.toVector),
      Left(Vector(RunOptions.Refused.DuplicateRole(AgentRole.Extractor)))
    )
    Vector("local:first > local:first", "incomplete", " ").foreach { model =>
      val asked = readFromString[RunInfo.Start](
        s"""{"pipeline":"enrich-source","target":"fixture","modelFor":[{"role":"extractor","model":"$model"}]}"""
      )
      assert(RunOptionsParser.started(asked, RunJobs.Document("{}")).isLeft)
    }

  test("starts without public options preserve opaque parameters for other registered workflows"):
    val asked = readFromString[RunInfo.Start]("""{"pipeline":"scripted","target":"fixture"}""")
    val opaque = RunJobs.Document("""{"a":1,"z":2}""")
    assertEquals(RunOptionsParser.started(asked, opaque), Right(opaque))

  test("written options read back as the same options, and no options write an empty object"):
    assertEquals(RunOptionsParser.written(RunOptions.none), RunJobs.Document("{}"))
    assertEquals(RunOptionsParser.read(RunOptionsParser.written(RunOptions.none)), Right(RunOptions.none))
    val chain = Chain.Spec.chain(Chain.Spec("local:first > local:second")).fold(p => fail(p.toString), identity)
    val full = RunOptions(
      fix = Some(RunOptions.Switch.On),
      rounds = Some(RunOptions.Count(3)),
      title = Some(RunOptions.Text("Ostia's harbour")),
      kind = Some(RunOptions.Text("overview")),
      query = Some(RunOptions.Text("harbour")),
      topics = Some(Vector(RunOptions.Text("ports"))),
      tags = Some(Vector(RunOptions.Text("rome"))),
      modelFor = Vector(RunOptions.Model(AgentRole.Planner, chain)),
      notes = Vector(RunOptions.Text("look at the moles")),
      chainReview = Some(RunOptions.Switch.Off),
      minSources = Some(RunOptions.Count(5)),
      maxArticles = Some(RunOptions.Count(6)),
      autoIngest = Some(RunOptions.Count(1)),
      hint = Some(RunOptions.Hint(9L)),
      subGoals = Some(RunOptions.Count(0)),
      oaBacklog = Some(RunOptions.Switch.On)
    )
    assertEquals(RunOptionsParser.read(RunOptionsParser.written(full)), Right(full))
    assertEquals(Chain.Spec.chain(Chain.Spec.written(chain)).map(_.models), Right(chain.models))
