package com.histmersion
package plugins.aicli

import plugin.api.{AiMessage, AiRuntime, AiTool, AiTurn, AiUsage, Json}

import scala.annotation.tailrec
import scala.language.experimental.captureChecking

final case class ClaudeStream(
    conversation: Vector[AiMessage],
    result: Option[ClaudeStream.Result],
    usage: AiUsage,
    served: Vector[AiRuntime.Ran.Served],
    model: Option[AiTurn.ServedBy],
    mcp: Option[String],
    windows: Vector[AiRuntime.Plan.Window]
)

object ClaudeStream:
  enum Outcome derives CanEqual:
    case Error, Success

  final case class Result(
      subtype: Option[String],
      outcome: Outcome,
      text: Option[String],
      structured: Option[Json],
      turns: Int,
      denials: Vector[String],
      errors: Vector[String],
      terminal: Option[String]
  ):
    def said: String = text.mkString

  def zero: AiUsage =
    AiUsage(AiUsage.Tokens(0L), AiUsage.Tokens(0L), AiUsage.Tokens(0L), AiUsage.Tokens(0L), AiUsage.Tokens(0L))

  def parse(lines: Vector[String], server: String): ClaudeStream =
    val events = lines.map(_.trim).filter(_.startsWith("{")).flatMap(line => Json.parse(line).toOption)
    @tailrec def next(rest: List[Json], reading: Reading): Reading = rest match
      case Nil            => reading
      case event :: later => next(later, reading.next(event, server))
    val read = next(events.toList, Reading.start)
    ClaudeStream(
      read.conversation,
      read.result,
      read.usage.getOrElse(zero),
      read.served,
      read.served.headOption.map(_.model).orElse(read.model),
      read.mcp,
      events.flatMap(ClaudeRateLimit.of).flatMap(_.windows)
    )

  private[aicli] def field(json: Json, names: String*): Option[Json] =
    names.foldLeft(Option(json))((found, name) => found.flatMap(_.asObject).flatMap(_(name)))

  private[aicli] def text(json: Json, names: String*): Option[String] = field(json, names*).flatMap(_.asString)

  private def tokens(json: Json, keys: String*): Long =
    keys.iterator.flatMap(key => field(json, key).flatMap(_.asLong)).nextOption().getOrElse(0L)

  private def usageOf(json: Json): AiUsage =
    val input = tokens(json, "input_tokens", "inputTokens")
    val output = tokens(json, "output_tokens", "outputTokens")
    val read = tokens(json, "cache_read_input_tokens", "cacheReadInputTokens")
    val written = tokens(json, "cache_creation_input_tokens", "cacheCreationInputTokens")
    AiUsage(
      input = AiUsage.Tokens.of(input + read + written),
      output = AiUsage.Tokens.of(output),
      cacheRead = AiUsage.Tokens.of(read),
      cacheWrite = AiUsage.Tokens.of(written),
      reasoning = AiUsage.Tokens(0L)
    )

  def sum(usages: Vector[AiUsage]): AiUsage =
    def total(part: AiUsage => AiUsage.Tokens): AiUsage.Tokens = AiUsage.Tokens.of(usages.map(part(_).plain).sum)
    AiUsage(
      input = total(_.input),
      output = total(_.output),
      cacheRead = total(_.cacheRead),
      cacheWrite = total(_.cacheWrite),
      reasoning = total(_.reasoning)
    )

  private def said(content: Json): String =
    content.asString match
      case Some(whole) => whole
      case None        => content.asArray.toVector.flatten.flatMap(block => text(block, "text")).mkString("\n")

  final private case class Reading(
      conversation: Vector[AiMessage],
      names: Map[String, String],
      result: Option[Result],
      usage: Option[AiUsage],
      served: Vector[AiRuntime.Ran.Served],
      model: Option[AiTurn.ServedBy],
      mcp: Option[String]
  ):
    def next(event: Json, server: String): Reading =
      text(event, "type") match
        case Some("system") if text(event, "subtype").contains("init")                => initialised(event, server)
        case Some("assistant") if field(event, "parent_tool_use_id").forall(_.isNull) => answered(event, server)
        case Some("user")                                                             => resulted(event)
        case Some("result")                                                           => ended(event)
        case Some(_) | None                                                           => this

    private def initialised(event: Json, server: String): Reading =
      val status = field(event, "mcp_servers")
        .flatMap(_.asArray)
        .toVector
        .flatten
        .find(entry => text(entry, "name").contains(server))
        .flatMap(entry => text(entry, "status"))
        .filterNot(status => status == "connected" || status == "pending")
      Reading(
        conversation,
        names,
        result,
        usage,
        served,
        text(event, "model").map(AiTurn.ServedBy.of).orElse(model),
        status
      )

    private def answered(event: Json, server: String): Reading =
      val blocks = field(event, "message", "content").flatMap(_.asArray).toVector.flatten
      val words = blocks.filter(block => text(block, "type").contains("text")).flatMap(text(_, "text")).mkString("\n")
      val calls = blocks.filter(block => text(block, "type").contains("tool_use")).flatMap { block =>
        for
          id <- text(block, "id")
          name <- text(block, "name")
        yield AiTool.Call(
          AiTool.Call.Id.of(id),
          AiTool.Name.of(name.stripPrefix(s"mcp__${server}__")),
          AiTool.Call.Input.of(field(block, "input").fold("{}")(_.render))
        )
      }
      Reading(
        conversation :+ AiMessage.Assistant(AiMessage.Text.of(words), calls),
        names ++ calls.map(call => call.id.plain -> call.tool.plain),
        result,
        usage,
        served,
        model,
        mcp
      )

    private def resulted(event: Json): Reading =
      val results = field(event, "message", "content")
        .flatMap(_.asArray)
        .toVector
        .flatten
        .filter(block => text(block, "type").contains("tool_result"))
        .flatMap { block =>
          for
            id <- text(block, "tool_use_id")
            name <- names.get(id)
          yield AiMessage.ToolResult(
            AiTool.Call.Id.of(id),
            AiTool.Name.of(name),
            AiMessage.Text.of(field(block, "content").fold("")(said))
          )
        }
      Reading(conversation ++ results, names, result, usage, served, model, mcp)

    private def ended(event: Json): Reading =
      val perModel = field(event, "modelUsage").flatMap(_.asObject).toVector.flatMap(_.fields)
      val total =
        if perModel.nonEmpty then sum(perModel.map((_, usage) => usageOf(usage)))
        else field(event, "usage").fold(zero)(usageOf)
      val models = perModel
        .map((name, usage) => AiRuntime.Ran.Served(AiTurn.ServedBy.of(name), usageOf(usage)))
        .sortBy(entry => (-entry.usage.output.plain, entry.model.plain))
      val ending = Result(
        subtype = text(event, "subtype"),
        outcome =
          if field(event, "is_error").flatMap(_.asBoolean).contains(true) then Outcome.Error else Outcome.Success,
        text = text(event, "result"),
        structured = field(event, "structured_output").filterNot(_.isNull),
        turns = field(event, "num_turns").flatMap(_.asInt).getOrElse(turns),
        denials = field(event, "permission_denials")
          .flatMap(_.asArray)
          .toVector
          .flatten
          .map(denial => text(denial, "tool_name").getOrElse(denial.render)),
        errors = field(event, "errors")
          .flatMap(_.asArray)
          .toVector
          .flatten
          .map(error => error.asString.getOrElse(error.render)),
        terminal = text(event, "terminal_reason")
      )
      Reading(conversation, names, Some(ending), Some(total), models, model, mcp)

    private def turns: Int = conversation.count {
      case AiMessage.Assistant(_, _)                         => true
      case AiMessage.User(_) | AiMessage.ToolResult(_, _, _) => false
    }

  private object Reading:
    def start: Reading = Reading(Vector.empty, Map.empty, None, None, Vector.empty, None, None)
