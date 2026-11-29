package com.histmersion
package domain.automation.agents
import com.histmersion.util.json.RawJson.*
import hearth.kindlings.jsoniterjson.Json

import com.histmersion.domain.automation.workflows.{ToolContribution, ToolName}
import com.histmersion.domain.Creator
import sttp.ai.core.agent.AgentTool
import sttp.shared.Identity

final class Toolbox(contributed: List[ToolContribution]):
  private val byName = contributed.map(c => c.name -> c).toMap

  def names: List[ToolName] = contributed.map(_.name)

  def tools(allow: List[ToolName])(using Creator.New): List[AgentTool[Identity, ?]] = allow.distinct.flatMap(tool)

  def tool(t: ToolName)(using Creator.New): Option[AgentTool[Identity, ?]] = byName.get(t).map(_.agentTool)

object Toolbox:
  def inputSchema(t: AgentTool[Identity, ?]): Json =
    def untitled(j: Json) = j.asObject.fold(j)(o => Json.fromJsonObject(o.remove("title")))
    untitled(SttpAiJson.inputSchema(t)).asObject.fold(Json.Null) { o =>
      val top = o.remove("$schema")
      Json.fromJsonObject(
        top("$defs")
          .flatMap(_.asObject)
          .fold(top)(ds => top.updated("$defs", Json.fromJsonObject(ds.mapValues(untitled))))
      )
    }
