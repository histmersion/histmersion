package com.histmersion
package plugins.aihttp

import plugin.api.{AiHttp, AiMessage, AiTurn, Json}

import scala.language.experimental.captureChecking

final case class ChatRequest(json: Json):
  def body: AiHttp.Body = AiHttp.Body.of(json.render)

object ChatRequest:
  def of(request: AiTurn.Request, tools: ProviderSettings.ToolSchemas): ChatRequest =
    val system = Json.obj(Vector("content" -> Json.string(request.system.plain), "role" -> Json.string("system")))
    val format = request.answer.flatMap(answer =>
      Json.parse(answer.schema.plain).toOption.map { schema =>
        Json.obj(
          Vector(
            "type" -> Json.string("json_schema"),
            "json_schema" -> Json.obj(
              Vector(
                "name" -> Json.string("final_response"),
                "strict" -> Json.boolean(value = true),
                "schema" -> SchemaJson(schema).strict.json
              ) ++ answer.description.map(description => "description" -> Json.string(description.plain))
            )
          )
        )
      }
    )
    val strict = tools == ProviderSettings.ToolSchemas.Strict
    val offered = Option.when(request.tools.nonEmpty)(Json.array(request.tools.map { tool =>
      val raw = Json.parse(tool.input.plain).getOrElse(Json.obj(Vector.empty))
      val schema = if strict then SchemaJson(raw).strict.json else raw
      val parameters = Json.obj(schema.asObject.fold(Vector.empty[(String, Json)])(_.fields.toMap.toVector))
      Json.obj(
        Vector(
          "type" -> Json.string("function"),
          "function" -> Json.obj(
            Vector(
              "name" -> Json.string(tool.name.plain),
              "description" -> Json.string(tool.description.plain),
              "parameters" -> parameters
            ) ++ Option.when(strict)("strict" -> Json.boolean(value = true))
          )
        )
      )
    }))
    ChatRequest(
      Json.obj(
        Vector(
          "messages" -> Some(Json.array(system +: request.messages.map(message))),
          "model" -> Some(Json.string(request.model.plain)),
          "response_format" -> format,
          "tools" -> offered,
          "max_completion_tokens" -> Option.when(request.maxTokens.plain > 0)(
            Json.number(BigDecimal(request.maxTokens.plain))
          )
        ).collect { case (key, Some(value)) => key -> value }
      )
    )

  private def message(entry: AiMessage): Json = entry match
    case AiMessage.User(text) =>
      Json.obj(Vector("content" -> Json.string(text.plain), "role" -> Json.string("user")))
    case AiMessage.Assistant(text, calls) =>
      val called = calls.map(call =>
        Json.obj(
          Vector(
            "type" -> Json.string("function"),
            "function" -> Json.obj(
              Vector("arguments" -> Json.string(call.input.plain), "name" -> Json.string(call.tool.plain))
            ),
            "id" -> Json.string(call.id.plain)
          )
        )
      )
      Json.obj(
        Vector("content" -> Json.string(text.plain)) ++
          Option.when(called.nonEmpty)("tool_calls" -> Json.array(called)) ++
          Vector("role" -> Json.string("assistant"))
      )
    case AiMessage.ToolResult(call, _, output) =>
      Json.obj(
        Vector(
          "content" -> Json.string(output.plain),
          "tool_call_id" -> Json.string(call.plain),
          "role" -> Json.string("tool")
        )
      )
