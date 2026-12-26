package com.histmersion
package plugins.aihttp

import plugin.api.{AiFailure, AiHttp, AiStop, AiTool, AiTurn, AiUsage, Http, Json}

import scala.language.experimental.captureChecking

final case class AnthropicAnswer(url: Http.Url, answer: AiHttp.Answer):
  def turn: Either[AiFailure, AiTurn] =
    val said = answer.body.plain
    if answer.status.plain / 100 != 2 then Left(AiFailure.Answered(url, answer.status, AiFailure.Reason.of(said)))
    else
      Json.parse(said) match
        case Left(_)     => Left(AiFailure.Unreadable(url, AiFailure.Reason("the answer is not JSON")))
        case Right(json) =>
          AnthropicAnswer.message(AnswerNode.root(json)) match
            case Right(turn) => Right(turn)
            case Left(_)     =>
              AnthropicAnswer.error(AnswerNode.root(json)) match
                case Right(message) => Left(AiFailure.Answered(url, answer.status, AiFailure.Reason.of(message)))
                case Left(reason)   =>
                  Left(
                    AnthropicAnswer.charged(
                      AnswerNode.root(json),
                      AiFailure.Unreadable(url, AiFailure.Reason.of(reason))
                    )
                  )

object AnthropicAnswer:
  private def charged(node: AnswerNode, failure: AiFailure): AiFailure =
    usage(node.field("usage")).fold(_ => failure, spent => AiFailure.Charged(failure, spent))

  private enum Block:
    case Text(text: String)
    case Use(call: AiTool.Call)
    case Other

  private def known: Set[String] = Set("image", "tool_result", "document", "web_search_tool_result")

  private def error(node: AnswerNode): Either[String, String] =
    for
      _ <- node.anObject
      detail = node.field("error")
      _ <- detail.anObject
      _ <- detail.field("type").string
      message <- detail.field("message").string
    yield message

  private def block(node: AnswerNode): Either[String, Block] =
    node.field("type").optionalString.flatMap {
      case Some("text")     => node.anObject.flatMap(_ => node.field("text").string).map(Block.Text(_))
      case Some("thinking") => node.anObject.flatMap(_ => node.field("thinking").string).map(_ => Block.Other)
      case Some(kind @ ("tool_use" | "server_tool_use")) =>
        for
          _ <- node.anObject
          id <- node.field("id").string
          name <- node.field("name").string
          input <- node.field("input").rendered
        yield
          if kind == "tool_use" then
            Block.Use(AiTool.Call(AiTool.Call.Id.of(id), AiTool.Name.of(name), AiTool.Call.Input.of(input)))
          else Block.Other
      case Some(kind) if known.contains(kind) => Right(Block.Other)
      case other                              => Left(s"no content block of type ${other.getOrElse("none")}")
    }

  private def usage(node: AnswerNode): Either[String, AiUsage] =
    for
      _ <- node.anObject
      input <- node.field("input_tokens").long
      output <- node.field("output_tokens").long
      read <- node.field("cache_read_input_tokens").optionalLong
      written <- node.field("cache_creation_input_tokens").optionalLong
    yield
      val cached = read.getOrElse(0L)
      val wrote = written.getOrElse(0L)
      AiUsage(
        input = AiUsage.Tokens.of(input + cached + wrote),
        output = AiUsage.Tokens.of(output),
        cacheRead = AiUsage.Tokens.of(cached),
        cacheWrite = AiUsage.Tokens.of(wrote),
        reasoning = AiUsage.Tokens.of(0L)
      )

  private def message(node: AnswerNode): Either[String, AiTurn] =
    for
      _ <- node.anObject
      _ <- node.field("id").string
      _ <- node.field("type").string
      _ <- node.field("role").string
      blocks <- node.field("content").each((element, _) => block(element))
      model <- node.field("model").string
      stop <- node.field("stop_reason").optionalString
      _ <- node.field("stop_sequence").optionalString
      spent <- usage(node.field("usage"))
    yield AiTurn(
      blocks.collectFirst { case Block.Text(text) => AiTurn.Text.of(text) },
      blocks.collect { case Block.Use(call) => call },
      stop match
        case Some("end_turn") | None => AiStop.EndTurn
        case Some("tool_use")        => AiStop.ToolUse
        case Some("max_tokens")      => AiStop.MaxTokens
        case Some(_)                 => AiStop.Other
      ,
      Some(spent),
      Some(AiTurn.ServedBy.of(model))
    )
