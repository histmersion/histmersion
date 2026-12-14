package com.histmersion
package operations.registry

import api.kernel.creator.Creation
import api.kernel.operation.Surface
import domain.kernel.creator.Creator

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class RequestedCreatorSuite extends FunSuite:
  private def code: Creation.By =
    Creation.By(Some(Creation.Plugin("fixture")), Some(Creation.Workflow("read")), None, None, None)

  test("unnamed HTTP and MCP calls retain their actual surface while an explicit HTTP via means manual"):
    assertEquals(RequestedCreator.read(None, None, Surface.Rest), Right(Creator.Unattributed(Creator.Surface.Rest)))
    assertEquals(RequestedCreator.read(None, None, Surface.Mcp), Right(Creator.Unattributed(Creator.Surface.Mcp)))
    assertEquals(
      RequestedCreator.read(None, Some(Creation.Via.Web), Surface.Rest),
      Right(Creator.Manual(Creator.Part.Known(Creator.Surface.Web)))
    )
    assertEquals(
      RequestedCreator.read(None, Some(Creation.Via.Cli), Surface.Rest),
      Right(Creator.Manual(Creator.Part.Known(Creator.Surface.Cli)))
    )
    assertEquals(
      RequestedCreator.read(None, Some(Creation.Via.Rest), Surface.Rest),
      Right(Creator.Manual(Creator.Part.Known(Creator.Surface.Rest)))
    )
    assertEquals(
      RequestedCreator.read(None, Some(Creation.Via.Cli), Surface.Mcp),
      Right(Creator.Unattributed(Creator.Surface.Mcp))
    )

  test("a named code or model caller retains all requested provenance on its actual surface"):
    val expected = Creator.Automated(
      Creator.Part.Known(Creator.Plugin("fixture")),
      Creator.Part.Known(Creator.Workflow("read")),
      Creator.Part.Known(Creator.Agent.Code),
      Creator.Part.Known(Creator.Surface.Mcp)
    )
    assertEquals(RequestedCreator.read(Some(code), None, Surface.Mcp), Right(expected))
    val model = code
      .modify(_.agentDefinition)
      .setTo(Some(Creation.Definition("reader")))
      .modify(_.provider)
      .setTo(Some(Creation.Provider("fixture")))
      .modify(_.model)
      .setTo(Some(Creation.Model("reader/v1")))
    assertEquals(
      RequestedCreator.read(Some(model), None, Surface.Mcp),
      Right(
        Creator.Automated(
          Creator.Part.Known(Creator.Plugin("fixture")),
          Creator.Part.Known(Creator.Workflow("read")),
          Creator.Part.Known(
            Creator.Agent
              .Model(Creator.Definition("reader"), Creator.Provider("fixture"), Creator.LanguageModel("reader/v1"))
          ),
          Creator.Part.Known(Creator.Surface.Mcp)
        )
      )
    )

  test("independent malformed attribution fields are all retained and a partial model is refused"):
    val invalid = Creation.By(
      Some(Creation.Plugin("Bad Plugin")),
      Some(Creation.Workflow("Bad Workflow")),
      Some(Creation.Definition("Bad Agent")),
      Some(Creation.Provider("Bad Provider")),
      Some(Creation.Model("Bad Model"))
    )
    assertEquals(RequestedCreator.read(Some(invalid), None, Surface.Rest).left.map(_.toVector.size), Left(5))
    assertEquals(
      RequestedCreator
        .read(Some(code.modify(_.plugin).setTo(None).modify(_.workflow).setTo(None)), None, Surface.Rest)
        .left
        .map(_.toVector.size),
      Left(2)
    )
    assertEquals(
      RequestedCreator
        .read(Some(code.modify(_.agentDefinition).setTo(Some(Creation.Definition("reader")))), None, Surface.Mcp)
        .left
        .map(_.toVector),
      Left(Vector(RequestedCreator.Problem.PartialAgent))
    )
