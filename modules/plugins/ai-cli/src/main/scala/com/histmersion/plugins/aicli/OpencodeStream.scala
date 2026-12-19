package com.histmersion
package plugins.aicli

import plugin.api.{AiMessage, AiTool, AiUsage, Json}

import scala.annotation.tailrec
import scala.language.experimental.captureChecking

final case class OpencodeStream(
    conversation: Vector[AiMessage],
    said: Option[CliAnswer],
    usage: AiUsage,
    error: Option[String],
    turns: Int
)

object OpencodeStream:
  def parse(lines: Vector[String], server: String): OpencodeStream =
    val events = lines.map(_.trim).filter(_.startsWith("{")).flatMap(line => Json.parse(line).toOption)
    @tailrec def next(rest: List[Json], reading: OpencodeStream): OpencodeStream = rest match
      case Nil            => reading
      case event :: later => next(later, reading.next(event, server))
    next(events.toList, OpencodeStream(Vector.empty, None, ClaudeStream.zero, None, 0))

  private def count(json: Json, names: String*): Long = ClaudeStream.field(json, names*).flatMap(_.asLong).getOrElse(0L)

  extension (reading: OpencodeStream)
    private def next(event: Json, server: String): OpencodeStream =
      val part = ClaudeStream.field(event, "part").getOrElse(Json.obj(Vector.empty))
      ClaudeStream.text(event, "type") match
        case Some("text")     => ClaudeStream.text(part, "text").fold(reading)(reading.answered)
        case Some("tool_use") =>
          val called = for
            id <- ClaudeStream.text(part, "callID").orElse(ClaudeStream.text(part, "id"))
            tool <- ClaudeStream.text(part, "tool")
          yield AiTool.Call(
            AiTool.Call.Id.of(id),
            AiTool.Name.of(tool.stripPrefix(s"${server}_")),
            AiTool.Call.Input.of(ClaudeStream.field(part, "state", "input").fold("{}")(_.render))
          )
          called.fold(reading)(reading.called(part, _))
        case Some("step_finish") =>
          reading.finished(ClaudeStream.field(part, "tokens").getOrElse(Json.obj(Vector.empty)))
        case Some("error") =>
          val error = ClaudeStream.field(event, "error")
          reading.failed(
            ClaudeStream
              .text(event, "error", "data", "message")
              .orElse(ClaudeStream.text(event, "error", "message"))
              .orElse(error.map(_.render))
              .getOrElse("error")
          )
        case Some(_) | None => reading

    private def answered(words: String): OpencodeStream =
      OpencodeStream(
        reading.conversation :+ AiMessage.Assistant(AiMessage.Text.of(words), Vector.empty),
        Some(CliAnswer(words)),
        reading.usage,
        reading.error,
        reading.turns
      )

    private def called(part: Json, call: AiTool.Call): OpencodeStream =
      val output = ClaudeStream
        .text(part, "state", "output")
        .orElse(ClaudeStream.text(part, "state", "error").map(message => s"error: $message"))
        .mkString
      OpencodeStream(
        reading.conversation :+ AiMessage.Assistant(AiMessage.Text.of(""), Vector(call)) :+
          AiMessage.ToolResult(call.id, call.tool, AiMessage.Text.of(output)),
        reading.said,
        reading.usage,
        reading.error,
        reading.turns
      )

    private def finished(tokens: Json): OpencodeStream =
      val read = count(tokens, "cache", "read")
      val written = count(tokens, "cache", "write")
      OpencodeStream(
        reading.conversation,
        reading.said,
        ClaudeStream.sum(
          Vector(
            reading.usage,
            AiUsage(
              input = AiUsage.Tokens.of(count(tokens, "input") + read + written),
              output = AiUsage.Tokens.of(count(tokens, "output") + count(tokens, "reasoning")),
              cacheRead = AiUsage.Tokens.of(read),
              cacheWrite = AiUsage.Tokens.of(written),
              reasoning = AiUsage.Tokens(0L)
            )
          )
        ),
        reading.error,
        reading.turns + 1
      )

    private def failed(error: String): OpencodeStream =
      OpencodeStream(reading.conversation, reading.said, reading.usage, Some(error), reading.turns)
