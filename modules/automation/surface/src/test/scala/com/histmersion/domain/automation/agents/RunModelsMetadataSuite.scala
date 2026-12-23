package com.histmersion
package domain.automation.agents

import domain.kernel.problem.Problems

import munit.FunSuite

final class RunModelsMetadataSuite extends FunSuite:
  private def tool[T <: AgentTool](
      descriptive: AgentTool.Contribution.Description,
      fragment: AgentTool.Contribution.Schema,
      document: Option[AgentTool.Contribution.Schema]
  )(using AgentTool.Named[T]): AgentTool.Contribution.Of[T] = new AgentTool.Contribution.Of[T]:
    def description: AgentTool.Contribution.Description = descriptive
    def inputSchema: AgentTool.Contribution.Schema = fragment
    override def modelSchema: AgentTool.Contribution.Schema = document.getOrElse(super.modelSchema)
    def reads: Set[AgentTool.Contribution.Read] = Set(AgentTool.Contribution.Read.Library)
    def call(arguments: AgentTool.Contribution.Arguments)(using
        AgentTool.Grant[T]
    ): Either[Problems, AgentTool.Contribution.Answer] =
      val _ = arguments
      throw IllegalStateException("metadata rendering called a tool")

  test("model tools retain declared order and their full schema independently of MCP fragments"):
    val search = tool[AgentTool.Search](
      AgentTool.Contribution.Description("search"),
      AgentTool.Contribution.Schema("{\"title\":\"fragment\"}"),
      Some(AgentTool.Contribution.Schema("{\"title\":\"search model\"}"))
    )
    val facets = tool[AgentTool.Facets](
      AgentTool.Contribution.Description("facets"),
      AgentTool.Contribution.Schema("{}"),
      Some(AgentTool.Contribution.Schema("{\"title\":\"facets model\"}"))
    )
    val offered = RunModels.offered(
      Vector(search, facets),
      allowed = Vector(ToolName("facets"), ToolName("search"), ToolName("facets")),
      available = Vector(ToolName("search"), ToolName("facets"))
    )
    assertEquals(offered.map(_.name), Vector(ToolName("facets"), ToolName("search")))
    assertEquals(offered.map(_.input), Vector(facets.modelSchema, search.modelSchema))
    assertEquals(offered.map(_.description), Vector(facets.description, search.description))

  test("an allowed name needs both a lent tool and a contributed implementation"):
    val search = tool[AgentTool.Search](
      AgentTool.Contribution.Description("search"),
      AgentTool.Contribution.Schema("{}"),
      None
    )
    assertEquals(
      RunModels.offered(
        Vector(search),
        allowed = Vector(ToolName("search"), ToolName("facets")),
        available = Vector(ToolName("facets"))
      ),
      Vector.empty
    )
    assertEquals(
      RunModels.offered(Vector(search), allowed = Vector.empty, available = Vector(ToolName("search"))),
      Vector.empty
    )

  test("a contribution without a model-specific schema retains its existing schema"):
    val source = tool[AgentTool.GetSource](
      AgentTool.Contribution.Description("source"),
      AgentTool.Contribution.Schema("{\"type\":\"object\"}"),
      None
    )
    assertEquals(source.modelSchema, source.inputSchema)
