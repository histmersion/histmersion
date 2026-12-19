package com.histmersion
package domain.automation.agents.generation

import domain.automation.agents.{AgentDefinition, AgentRole, AgentTool, ToolName}

import munit.FunSuite

final class DefinitionFormatSuite extends FunSuite:
  private def offered: Vector[ToolName] =
    Vector(summon[AgentTool.Named[AgentTool.Search]].name, summon[AgentTool.Named[AgentTool.GetSource]].name)

  private def parsed(front: String): Either[Definition.Flaw, Definition] = written(front = front, body = "\nBody.\n")

  private def written(front: String, body: String): Either[Definition.Flaw, Definition] =
    DefinitionFormat
      .definition(
        AgentDefinition.Name("probe"),
        DefinitionFormat.Markdown.of(s"---\n$front\n---\n$body"),
        offered,
        AgentRole.values.toVector
      )
      .left
      .map(_.flaw)

  private def minimal = "name: probe\ndescription: d\nmodel-role: probe"

  test(
    "a minimal definition reads master's defaults: no tools, no web, no writes, six turns, every runtime but interactive"
  ):
    val definition = parsed(minimal).fold(flaw => fail(flaw.toString), identity)
    assertEquals(definition.tools, Vector.empty)
    assertEquals(definition.web, Definition.Web.None)
    assertEquals(definition.writes, Definition.Writes.None)
    assertEquals(definition.maxTurns, Definition.MaxTurns(6))
    assertEquals(definition.runtimes, AgentRuntime.values.toSet - AgentRuntime.Interactive)
    assertEquals(definition.body, Definition.Body("\nBody.\n"))

  test("the body keeps its leading newline and CRLF front matter is read as LF"):
    val crlf = DefinitionFormat.definition(
      AgentDefinition.Name("probe"),
      DefinitionFormat.Markdown.of("---\r\nname: probe\r\ndescription: d\r\nmodel-role: probe\r\n---\r\n\r\nB\r\n"),
      offered,
      AgentRole.values.toVector
    )
    assertEquals(crlf.map(_.body), Right(Definition.Body("\nB\n")))

  test("each malformed header is refused with its flaw"):
    assertEquals(
      DefinitionFormat
        .definition(AgentDefinition.Name("probe"), DefinitionFormat.Markdown.of("no header"), offered, Vector.empty)
        .left
        .map(_.flaw),
      Left(Definition.Flaw.NoHeader)
    )
    assertEquals(
      DefinitionFormat
        .definition(
          AgentDefinition.Name("probe"),
          DefinitionFormat.Markdown.of("---\nname: probe\n"),
          offered,
          Vector.empty
        )
        .left
        .map(_.flaw),
      Left(Definition.Flaw.HeaderUnclosed)
    )
    assertEquals(parsed("- a list"), Left(Definition.Flaw.HeaderNotMapping))
    assertEquals(parsed("name: [unclosed"), Left(Definition.Flaw.HeaderUnparsable))
    assertEquals(parsed("description: d\nmodel-role: probe"), Left(Definition.Flaw.NoName))
    assertEquals(parsed("name: other\ndescription: d\nmodel-role: probe"), Left(Definition.Flaw.NameNotFile("other")))
    assertEquals(parsed("name: probe\nmodel-role: probe"), Left(Definition.Flaw.NoDescription))
    assertEquals(
      parsed("name: probe\ndescription: d\nmodel-role: boss"),
      Left(Definition.Flaw.RoleUnknown(Some("boss")))
    )
    assertEquals(parsed(s"$minimal\nskills: one"), Left(Definition.Flaw.NotList("skills")))
    assertEquals(
      parsed(s"$minimal\ntools:\n  histmersion: [search, put_source]"),
      Left(Definition.Flaw.ToolsUnoffered(Vector("put_source")))
    )
    assertEquals(parsed(s"$minimal\ntools:\n  web: everything"), Left(Definition.Flaw.WebUnknown))
    assertEquals(parsed(s"$minimal\nwrites: always"), Left(Definition.Flaw.WritesUnknown))
    assertEquals(parsed(s"$minimal\nmax-turns: 0"), Left(Definition.Flaw.TurnsNotPositive))
    assertEquals(parsed(s"$minimal\nruntimes: [codex, emacs]"), Left(Definition.Flaw.RuntimesUnknown(Vector("emacs"))))
    assertEquals(parsed(s"$minimal\nruntimes: [interactive]"), Left(Definition.Flaw.InteractiveUnset))

  test("a role no workflow runs is refused"):
    assertEquals(
      DefinitionFormat
        .definition(
          AgentDefinition.Name("probe"),
          DefinitionFormat.Markdown.of(s"---\n$minimal\n---\n"),
          offered,
          Vector(AgentRole.Planner)
        )
        .left
        .map(_.flaw),
      Left(Definition.Flaw.RoleUnused(AgentRole.Probe, Vector(AgentRole.Planner)))
    )

  test("a skill must name itself"):
    val skill = DefinitionFormat.skill(Skill.Name("one"), DefinitionFormat.Markdown.of("---\nname: two\n---\nx"))
    assertEquals(skill.left.map(_.flaw), Left(Definition.Flaw.SkillNotNamed))

  test("an audience part is kept for its audience, dropped for another, and never leaves three blank lines"):
    val text = "a\n\n<!-- only:writer -->\nw\n<!-- /only:writer -->\n\n\nb"
    assertEquals(Canonical.forAudience(text, Set(Audience.Writer)), "a\n\nw\n\nb")
    assertEquals(Canonical.forAudience(text, Set(Audience.Headless)), "a\n\nb")

  test("markers that do not pair up, nest or name no audience are flaws"):
    assertEquals(
      Canonical.markerFlaws("<!-- only:reader --><!-- /only:reader -->"),
      Vector(Definition.Flaw.AudienceUnknown("reader"))
    )
    assertEquals(
      Canonical.markerFlaws("<!-- only:writer --><!-- only:headless --><!-- /only:headless -->"),
      Vector(Definition.Flaw.MarkerNested(audience = "headless", open = "writer"))
    )
    assertEquals(Canonical.markerFlaws("<!-- only:writer -->"), Vector(Definition.Flaw.MarkerUnclosed("writer")))
    assertEquals(Canonical.markerFlaws("<!-- /only:writer -->"), Vector(Definition.Flaw.MarkerUnopened("writer")))

  test("placeholders render per runtime; the wildcard reads as prose for a bare runtime"):
    val text = "Use {{tool:search}} or {{tool:*}}."
    assertEquals(Canonical.rendered(text, ToolStyle.Claude), "Use mcp__histmersion__search or mcp__histmersion__*.")
    assertEquals(Canonical.rendered(text, ToolStyle.Opencode), "Use histmersion_search or histmersion_*.")
    assertEquals(Canonical.rendered(text, ToolStyle.Bare), "Use search or the histmersion tools.")
    assertEquals(Canonical.placeholders(text + " {{tool:search}}"), Vector("search"))

  test("a missing include, a missing skill and an unknown placeholder are refused with the file that names them"):
    val definition = written(front = s"$minimal\ninclude: [absent]\nskills: [gone]", body = "\n{{tool:nothing}}\n")
      .fold(flaw => fail(flaw.toString), identity)
    val refused = Canonical(Vector(definition), Vector.empty, Vector.empty).refusals(Set.empty).map(_.flaw)
    assertEquals(
      refused,
      Vector(
        Definition.Flaw.IncludeMissing(Fragment.Name("absent")),
        Definition.Flaw.SkillMissing(Skill.Name("gone")),
        Definition.Flaw.ToolUnknown("nothing")
      )
    )
