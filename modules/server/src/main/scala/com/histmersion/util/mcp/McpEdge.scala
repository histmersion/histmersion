package com.histmersion
package util.mcp

import chimp.protocol.ToolContent
import chimp.server.{McpServer, ServerContext, ServerTool, ToolResult}
import com.histmersion.util.log.McpToolTracing
import sttp.shared.Identity

object McpEdge:
  type Tool = ServerTool[?, ?, Identity, ServerContext[Identity]]

  val ReadOn: String = "ask for less: the tool's own paging (offset, chars, limit, before) or a narrower filter"

  def server(tools: List[Tool], limits: () => McpConfig): McpServer[Identity] =
    McpServer(tools = tools.map(t => McpToolTracing.traced(capped(t, limits))))

  def capped[I, O](
      tool: ServerTool[I, O, Identity, ServerContext[Identity]],
      limits: () => McpConfig
  ): ServerTool[I, O, Identity, ServerContext[Identity]] =
    ServerTool(
      tool.name,
      tool.description,
      tool.inputSchema,
      ChimpJson.bounded(tool.inputDecoder, chars => limits().argumentsMaxChars.fits(chars)),
      tool.outputSchema,
      tool.annotations,
      (input, context, headers) => answer(tool.logic(input, context, headers), limits().resultMaxChars)
    )

  def answer[O](result: ToolResult[O], most: McpConfig.ResultMaxChars): ToolResult[O] =
    val texts = result.content.collect { case t: ToolContent.Text => t.text }
    if most.fits(texts.map(_.length).sum) then result
    else
      ToolResult(
        ToolContent.Text(text = most.cut(texts.mkString("\n\n"), ReadOn)) ::
          result.content.filterNot(_.isInstanceOf[ToolContent.Text]),
        result.structuredContent,
        result.isError
      )
