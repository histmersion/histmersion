package com.histmersion
package server

import domain.automation.agents.{AgentDefinition, AgentRole}
import domain.automation.goals.GoalPlanner
import domain.automation.workflows.Workflows
import domain.kernel.problem.Problem
import domain.library.workflows.acquire.AcquisitionPlanner as AcquisitionPlanner
import domain.library.workflows.enrich.Planner as EnrichmentPlanner
import kernel.boundary.text.Show.shown

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import munit.FunSuite

final class AgentToolboxSuite extends FunSuite:
  final private case class Tool(name: String, description: String, schema: String)
  final private case class Registered(tools: Vector[Tool], refused: Vector[Problem])

  private lazy val registered: Registered =
    val composition = TestResearchComposition(TestResearchDefaults.bundled, Vector.empty, TestResearchDefaults.owner)
    val registry: AgentRegistry^ = composition.agentRegistryWith(None)
    val contributions = registry.contributions
    Registered(
      tools = contributions.tools.map(tool =>
        Tool(name = tool.name.shown, description = tool.description.shown, schema = tool.inputSchema.shown)
      ),
      refused = Workflows.of(contributions).left.toOption.toVector.flatMap(_.toVector)
    )

  private def answer(name: String): Vector[String] =
    DataOracle.resource(s"m9/frozen/$name").linesIterator.toVector

  private def toolbox: Json = DataOracle.json(DataOracle.resource("m9/frozen/contract/toolbox.json"))

  private def compact(json: Json): String = writeToString(json)(using JsonCodec.jsonValueCodec)

  private def names: Vector[String] = registered.tools.map(_.name)

  private def withoutRequired(json: Json): Json = json match
    case Json.Obj(fields) =>
      Json.obj(
        fields.fields.filterNot(_._1 == "required").sortBy(_._1).map((key, value) => key -> withoutRequired(value))*
      )
    case Json.Arr(values) => Json.Arr(values.map(withoutRequired))
    case other            => other

  private def withoutDialect(json: Json): Json = json match
    case Json.Obj(fields) => Json.obj(fields.fields.filterNot(_._1 == "$schema")*)
    case other            => other

  private val nullable: Map[String, Vector[String]] = Map(
    "passages" -> Vector("regex"),
    "neighbors" -> Vector("kinds"),
    "check_edits" -> Vector("edits")
  )

  test("the derived goal-planner answer matches master apart from required collection fields"):
    val actual = DataOracle.json(GoalPlanner.shape.schema.shown)
    val expected = DataOracle.field(DataOracle.field(DataOracle.field(toolbox, "roles"), "goal-planner"), "answer")
    assertEquals(withoutRequired(actual), withoutRequired(expected))
    assertEquals(
      DataOracle.array(actual, "required").flatMap(_.asString).toSet,
      Set("rationale", "subGoals", "queries", "works")
    )
    val child = DataOracle.field(DataOracle.field(actual, "$defs"), "SubGoalAnswer")
    assertEquals(DataOracle.array(child, "required").flatMap(_.asString).toSet, Set("slug", "title", "tags"))

  test("the derived enrichment answers match master apart from required collection fields"):
    val shapes = Vector(
      "enrich-classify" -> EnrichmentPlanner.classificationShape,
      "enrich-findings" -> EnrichmentPlanner.findingsShape,
      "enrich-notes" -> EnrichmentPlanner.notesShape
    )
    shapes.foreach { (role, shape) =>
      val actual = DataOracle.json(shape.schema.shown)
      val expected = DataOracle.field(DataOracle.field(DataOracle.field(toolbox, "roles"), role), "answer")
      assertEquals(DataOracle.text(actual, "$schema"), "https://json-schema.org/draft/2020-12/schema", role)
      assertEquals(withoutRequired(withoutDialect(actual)), withoutRequired(expected), role)
    }

  test("the derived acquisition ranking answer matches master apart from its required pick collection"):
    val actual = DataOracle.json(AcquisitionPlanner.shape.schema.shown)
    val expected =
      DataOracle.field(DataOracle.field(DataOracle.field(toolbox, "roles"), "acquisition-ranker"), "answer")
    assertEquals(withoutRequired(actual), withoutRequired(expected))
    assertEquals(DataOracle.array(actual, "required").flatMap(_.asString).toSet, Set("picks"))

  private def nullified(schema: String, field: String): String =
    val at = schema.indexOf(s"\"$field\":{")
    val typed = schema.indexOf("\"type\":\"", at)
    val end = schema.indexOf('"', typed + 8)
    val kind = schema.substring(typed + 8, end)
    schema.substring(0, typed) + s"\"type\":[\"$kind\",\"null\"]" + schema.substring(end + 1)

  test("toolbox.json tools: each tool's name and description are the reference's"):
    val tools = DataOracle.field(toolbox, "tools")
    registered.tools.foreach { tool =>
      val reference = DataOracle.field(tools, tool.name)
      assertEquals(tool.name, DataOracle.text(reference, "name"))
      assertEquals(tool.description, DataOracle.text(reference, "description"))
    }

  test("toolbox.json tools: input schemas equal the reference's, but for fields a wire record cannot default"):
    val tools = DataOracle.field(toolbox, "tools")
    registered.tools.foreach { tool =>
      val reference = compact(DataOracle.field(DataOracle.field(tools, tool.name), "inputSchema"))
      val expected = nullable.getOrElse(tool.name, Vector.empty).foldLeft(reference)(nullified)
      assertEquals(compact(DataOracle.json(tool.schema)), expected, tool.name)
    }

  test("toolbox.json tools: seven schemas are the reference's byte for byte"):
    val tools = DataOracle.field(toolbox, "tools")
    val same = registered.tools.filter(tool =>
      compact(DataOracle.json(tool.schema)) ==
        compact(DataOracle.field(DataOracle.field(tools, tool.name), "inputSchema"))
    )
    assertEquals(same.map(_.name), names.filterNot(nullable.contains))

  test("toolbox.json roles: each definition offers the reference's tools"):
    val roles = DataOracle.field(toolbox, "roles")
    AgentDefinition.bundled.foreach { definition =>
      val reference = DataOracle.array(DataOracle.field(roles, definition.name.shown), "tools").flatMap(_.asString)
      assertEquals(definition.tools.map(_.shown), reference, definition.name.shown)
    }

  test("workflows.txt and engine.txt: the tool lines and the roster's tools"):
    assertEquals(names.map(name => s"tool $name"), answer("automation/workflows.txt").filter(_.startsWith("tool ")))
    assertEquals(names.map(name => s"tool\t$name"), answer("registries/engine.txt").filter(_.startsWith("tool\t")))
    assertEquals(
      Vector(s"roster tools\t${names.mkString(",")}"),
      answer("registries/engine.txt").filter(_.startsWith("roster tools"))
    )

  test("workflows.txt: every definition's agent line; engine.txt: the roster's roles are the roles there are"):
    assertEquals(
      AgentDefinition.bundled.map(definition =>
        s"agent ${definition.name.shown}\ttools=${definition.tools.map(_.shown).mkString(",")}"
      ),
      answer("automation/workflows.txt").filter(_.startsWith("agent "))
    )
    assertEquals(
      Vector(s"roster roles\t${AgentRole.values.toVector.map(_.name.shown).mkString(",")}"),
      answer("registries/engine.txt").filter(_.startsWith("roster roles"))
    )

  test("the real contributions register every tool once and leave only the roles no workflow registers yet"):
    val waiting = AgentDefinition.bundled
      .filterNot(_.role == AgentRole.Probe)
      .map(definition => Workflows.Refused.RoleUnused(definition.name, definition.role, Vector(AgentRole.Probe)))
    assertEquals(registered.refused, waiting)
