package com.histmersion
package plugins.aicli

import plugin.api.{AiMessage, AiTool, AiUsage, Json}

import scala.annotation.tailrec
import scala.language.experimental.captureChecking

final case class CodexStream(
    conversation: Vector[AiMessage],
    said: Option[CliAnswer],
    usage: AiUsage,
    error: Option[String],
    turns: Int
)

object CodexStream:
  def parse(lines: Vector[String]): CodexStream =
    val events = lines.map(_.trim).filter(_.startsWith("{")).flatMap(line => Json.parse(line).toOption)
    @tailrec def next(rest: List[Json], reading: CodexStream): CodexStream = rest match
      case Nil            => reading
      case event :: later => next(later, reading.next(event))
    next(events.toList, CodexStream(Vector.empty, None, ClaudeStream.zero, None, 0))

  private def tokens(json: Json, key: String): AiUsage.Tokens =
    AiUsage.Tokens.of(ClaudeStream.field(json, key).flatMap(_.asLong).getOrElse(0L))

  extension (reading: CodexStream)
    private def next(event: Json): CodexStream =
      ClaudeStream.text(event, "type") match
        case Some("item.completed") => reading.completed(ClaudeStream.field(event, "item").getOrElse(event))
        case Some("turn.completed") => reading.counted(ClaudeStream.field(event, "usage").getOrElse(event))
        case Some("turn.failed")    =>
          reading.failed(Some(ClaudeStream.text(event, "error", "message").getOrElse("turn failed")))
        case Some("error")  => reading.failed(reading.error.orElse(ClaudeStream.text(event, "message")))
        case Some(_) | None => reading

    private def completed(item: Json): CodexStream =
      ClaudeStream.text(item, "type") match
        case Some("agent_message") =>
          ClaudeStream
            .text(item, "text")
            .fold(reading)(words =>
              CodexStream(
                reading.conversation :+ AiMessage.Assistant(AiMessage.Text.of(words), Vector.empty),
                Some(CliAnswer(words)),
                reading.usage,
                reading.error,
                reading.turns + 1
              )
            )
        case Some("mcp_tool_call") =>
          val called = for
            id <- ClaudeStream.text(item, "id")
            tool <- ClaudeStream.text(item, "tool")
          yield AiTool.Call(
            AiTool.Call.Id.of(id),
            AiTool.Name.of(tool),
            AiTool.Call.Input.of(ClaudeStream.field(item, "arguments").fold("{}")(_.render))
          )
          called.fold(reading)(reading.called(item, _))
        case Some(_) | None => reading

    private def called(item: Json, call: AiTool.Call): CodexStream =
      val result = ClaudeStream
        .field(item, "result", "content")
        .flatMap(_.asArray)
        .toVector
        .flatten
        .flatMap(ClaudeStream.text(_, "text"))
        .mkString("\n")
      val output = ClaudeStream.text(item, "error", "message").fold(result)(message => s"error: $message")
      CodexStream(
        reading.conversation :+ AiMessage.Assistant(AiMessage.Text.of(""), Vector(call)) :+
          AiMessage.ToolResult(call.id, call.tool, AiMessage.Text.of(output)),
        reading.said,
        reading.usage,
        reading.error,
        reading.turns
      )

    private def counted(usage: Json): CodexStream =
      CodexStream(
        reading.conversation,
        reading.said,
        ClaudeStream.sum(
          Vector(
            reading.usage,
            AiUsage(
              input = tokens(usage, "input_tokens"),
              output = tokens(usage, "output_tokens"),
              cacheRead = tokens(usage, "cached_input_tokens"),
              cacheWrite = tokens(usage, "cache_write_input_tokens"),
              reasoning = AiUsage.Tokens(0L)
            )
          )
        ),
        reading.error,
        reading.turns
      )

    private def failed(error: Option[String]): CodexStream =
      CodexStream(reading.conversation, reading.said, reading.usage, error, reading.turns)
