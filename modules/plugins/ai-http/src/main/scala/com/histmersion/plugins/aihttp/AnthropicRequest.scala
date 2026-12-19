package com.histmersion
package plugins.aihttp

import plugin.api.{AiFailure, AiHttp, AiMessage, AiTool, AiTurn, Json}

import scala.annotation.tailrec
import scala.language.experimental.captureChecking

final case class AnthropicRequest(json: Json):
  def body: AiHttp.Body = AiHttp.Body.of(json.render)

object AnthropicRequest:
  def of(request: AiTurn.Request): Either[AiFailure, AnthropicRequest] =
    messages(request.messages.toList, Vector.empty).map { conversation =>
      val tools = Option.when(request.tools.nonEmpty)(Json.array(request.tools.map { tool =>
        Json.obj(
          Vector(
            "name" -> Json.string(tool.name.plain),
            "description" -> Json.string(tool.description.plain),
            "input_schema" -> SchemaJson(parsed(tool.input.plain)).objectTyped.json
          )
        )
      }))
      val output = request.answer.flatMap(answer => Json.parse(answer.schema.plain).toOption).map { schema =>
        Json.obj(
          Vector(
            "format" -> Json.obj(
              Vector("type" -> Json.string("json_schema"), "schema" -> SchemaJson(schema).closed.json)
            )
          )
        )
      }
      AnthropicRequest(
        Json.obj(
          Vector(
            "model" -> Some(Json.string(request.model.plain)),
            "messages" -> Some(Json.array(conversation)),
            "system" -> Some(Json.string(request.system.plain)),
            "max_tokens" -> Some(Json.number(BigDecimal(request.maxTokens.plain))),
            "tools" -> tools,
            "output_config" -> output
          ).collect { case (key, Some(value)) => key -> value }
        )
      )
    }

  private def parsed(text: String): Json = Json.parse(text).getOrElse(Json.obj(Vector.empty))

  private def text(content: String): Json =
    Json.obj(Vector("text" -> Json.string(content), "type" -> Json.string("text")))

  private def message(role: String, content: Vector[Json]): Json =
    withoutNulls(Json.obj(Vector("role" -> Json.string(role), "content" -> Json.array(content))))

  @tailrec private def messages(rest: List[AiMessage], built: Vector[Json]): Either[AiFailure, Vector[Json]] =
    rest match
      case Nil                             => Right(built)
      case AiMessage.User(content) :: tail => messages(tail, built :+ message("user", Vector(text(content.plain))))
      case AiMessage.ToolResult(call, _, output) :: tail =>
        val block = Json.obj(
          Vector(
            "tool_use_id" -> Json.string(call.plain),
            "content" -> Json.string(output.plain),
            "type" -> Json.string("tool_result")
          )
        )
        messages(tail, built :+ message("user", Vector(block)))
      case AiMessage.Assistant(said, calls) :: tail =>
        uses(calls.toList, Vector.empty) match
          case Left(failure) => Left(failure)
          case Right(blocks) =>
            val spoken = if said.plain.nonEmpty then Vector(text(said.plain)) else Vector.empty
            messages(tail, built :+ message("assistant", spoken ++ blocks))

  @tailrec private def uses(calls: List[AiTool.Call], built: Vector[Json]): Either[AiFailure, Vector[Json]] =
    calls match
      case Nil          => Right(built)
      case call :: tail =>
        Json.parse(call.input.plain).toOption.flatMap(_.asObject) match
          case None =>
            Left(
              AiFailure.Unsupported(AiFailure.Reason.of(s"the input of tool call ${call.id.plain} is no JSON object"))
            )
          case Some(input) =>
            val use = Json.obj(
              Vector(
                "id" -> Json.string(call.id.plain),
                "name" -> Json.string(call.tool.plain),
                "input" -> Json.obj(input.fields.toMap.toVector),
                "type" -> Json.string("tool_use")
              )
            )
            uses(tail, built :+ use)

  private def withoutNulls(json: Json): Json =
    json.asArray match
      case Some(values) => Json.array(values.map(withoutNulls))
      case None         =>
        json.asObject.fold(json)(fields =>
          Json.obj(fields.fields.filterNot(_._2.isNull).map((key, value) => key -> withoutNulls(value)))
        )
