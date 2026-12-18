package com.histmersion
package domain.automation.agents

import domain.automation.subjects.AgentRun
import util.nonempty.NonEmptyVector

import munit.FunSuite

final class ToolboxSuite extends FunSuite:
  private val step = AgentRun.Step(AgentRun.Id("run-1"), AgentRun.Step.Name("fix"))
  private val everything = AgentTool.Contribution.Read.values.toSet
  private val arguments = AgentTool.Contribution.Arguments("{}")

  test("a lent toolbox offers exactly the definition's tools, in the definition's order"):
    val offered = Toolbox.lent(AgentDefinition.ArticleFixer, AnsweringTool.contributed, everything, step)(
      summon[Toolbox[
        AgentTool.All[
          (
              AgentTool.GetSource,
              AgentTool.Passages,
              AgentTool.Neighbors,
              AgentTool.Search,
              AgentTool.Query,
              AgentTool.CheckEdits
          )
        ]
      ]].names
    )
    assertEquals(offered, AgentDefinition.ArticleFixer.tools)
    assertEquals(
      offered,
      Vector(
        ToolName("get_source"),
        ToolName("passages"),
        ToolName("neighbors"),
        ToolName("search"),
        ToolName("query"),
        ToolName("check_edits")
      )
    )

  test("the dispatcher answers an offered tool through its contribution"):
    val answer = Toolbox.lent(AgentDefinition.CompileWriter, AnsweringTool.contributed, everything, step)(
      summon[Toolbox[AgentTool.All[Tuple1[AgentTool.CheckEdits]]]].call(ToolName("check_edits"), arguments)
    )
    assertEquals(answer, Right(AgentTool.Contribution.Answer("check_edits answered")))

  test("a tool outside the definition is refused and never reached"):
    val answer = Toolbox.lent(AgentDefinition.CompileWriter, AnsweringTool.contributed, everything, step)(
      summon[Toolbox[AgentTool.All[Tuple1[AgentTool.CheckEdits]]]].call(ToolName("query"), arguments)
    )
    assertEquals(
      answer,
      Left(NonEmptyVector.one(Toolbox.Refused.NotOffered(ToolName("query"), Vector(ToolName("check_edits")))))
    )

  test("a definition without tools gets an empty dispatcher"):
    val offered =
      Toolbox.lent(AgentDefinition.HintReader, AnsweringTool.contributed, everything, step)(
        summon[Toolbox[AgentTool]].names
      )
    assertEquals(offered, Vector.empty)

  test("the starter's permissions withhold a tool whose reads they lack, and say so"):
    val (offered, withheld, answer) =
      Toolbox.lent(
        AgentDefinition.ArticlePlanner,
        AnsweringTool.contributed,
        Set(AgentTool.Contribution.Read.Library),
        step
      ) {
        val toolbox =
          summon[Toolbox[AgentTool.All[
            (AgentTool.Search, AgentTool.Facets, AgentTool.GetArticle, AgentTool.ArticleCoverage, AgentTool.GetSource)
          ]]]
        (toolbox.names, toolbox.withheld, toolbox.call(ToolName("get_article"), arguments))
      }
    assertEquals(offered, Vector(ToolName("search"), ToolName("facets"), ToolName("get_source")))
    assertEquals(withheld, Vector(ToolName("get_article"), ToolName("article_coverage")))
    assertEquals(answer, Left(NonEmptyVector.one(Toolbox.Refused.Withheld(ToolName("get_article")))))

  test("a definition's tools are the names of its type, so the table cannot drift from the grant"):
    assertEquals(
      AgentDefinition.ArticleSkeptic.tools,
      summon[AgentTool.Names[
        (
            AgentTool.GetSource,
            AgentTool.Passages,
            AgentTool.Neighbors,
            AgentTool.Search,
            AgentTool.Query,
            AgentTool.Followups
        )
      ]].names
    )

  test("the probe's toolbox, lent for its step, offers its one read"):
    val inside =
      Toolbox.lent(AgentDefinition.Probe, AnsweringTool.contributed, everything, step)(summon[Toolbox[AgentTool]].names)
    assertEquals(inside, Vector(ToolName("get_source")))
