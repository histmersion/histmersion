package com.histmersion.api.kernel.creator

import munit.FunSuite

final class CreationLineSuite extends FunSuite:
  private def made(kind: Creation.Kind, surface: Option[Creation.Surface]): Creation =
    Creation(kind = kind, surface = surface, plugin = None, workflow = None, agent = None, job = None)

  test("a creation reads as master's line: who, through which surface, and when"):
    assertEquals(
      made(Creation.Kind.Unattributed, Some(Creation.Surface.Rest)).line(Some("2026-01-02")),
      "Created by an unnamed caller via the REST API at 2026-01-02"
    )
    assertEquals(made(Creation.Kind.Manual, None).line(Some("TS")), "Created by a person at TS")
    assertEquals(
      made(Creation.Kind.Manual, Some(Creation.Surface.Cli)).line(None),
      "Created by a person via the command line"
    )

  test("an automated creation names its agent, workflow and plugin"):
    val agent = Creation.Agent(
      kind = Creation.Agent.Runner.Model,
      definition = Some(Creation.Definition("enricher")),
      provider = Some(Creation.Provider("anthropic")),
      model = Some(Creation.Model("opus"))
    )
    val automated = Creation(
      kind = Creation.Kind.Automated,
      surface = Some(Creation.Surface.Internal),
      plugin = Some(Creation.Plugin("oa-core")),
      workflow = Some(Creation.Workflow("enrich-source")),
      agent = Some(agent),
      job = None
    )
    assertEquals(
      automated.line(Some("TS")),
      "Created by the agent enricher (anthropic opus) in workflow enrich-source of oa-core via the server itself at TS"
    )
    assertEquals(made(Creation.Kind.Automated, None).who, "an automated caller")
    assertEquals(made(Creation.Kind.Unknown, None).who, "someone not recorded")
