package com.histmersion
package plugins.aihttp

import plugin.api.{AiFailure, AiHttp, AiStop, AiTool, AiTurn, AiUsage, Http, Json}

import scala.language.experimental.captureChecking

final case class ChatAnswer(url: Http.Url, answer: AiHttp.Answer):
  def turn: Either[AiFailure, AiTurn] =
    if answer.status.plain / 100 != 2 then
      Left(AiFailure.Answered(url, answer.status, AiFailure.Reason.of(ChatAnswer.said(answer))))
    else
      Json.parse(answer.body.plain) match
        case Left(_)     => Left(AiFailure.Unreadable(url, AiFailure.Reason("the answer is not JSON")))
        case Right(json) =>
          ChatAnswer
            .response(AnswerNode.root(json))
            .left
            .map(reason =>
              ChatAnswer.charged(AnswerNode.root(json), AiFailure.Unreadable(url, AiFailure.Reason.of(reason)))
            )

object ChatAnswer:
  private def charged(node: AnswerNode, failure: AiFailure): AiFailure =
    usage(node.field("usage")).fold(_ => failure, spent => AiFailure.Charged(failure, spent))

  private def rawErrorChars: Int = 500

  private def said(answer: AiHttp.Answer): String =
    val body = answer.body.plain
    val fallback = body.take(rawErrorChars)
    Json.parse(body).toOption.flatMap(_.asObject).flatMap(_("error")) match
      case None        => fallback
      case Some(error) =>
        val node = AnswerNode(Some(error), "error")
        node.anObject.flatMap(_ => node.field("message").optionalString) match
          case Right(Some(message)) => message
          case Right(None)          => s"statusCode: ${answer.status.plain}, response: $body"
          case Left(_)              => fallback

  private def orEmpty[A](node: AnswerNode, empty: A)(read: AnswerNode => Either[String, A]): Either[String, A] =
    node.present.fold(Right(empty))(_ => read(node))

  private def call(node: AnswerNode, index: Int): Either[String, AiTool.Call] =
    val function = node.field("function")
    for
      id <- node.field("id").optionalString
      _ <- function.anObject
      arguments <- function.field("arguments").string
      name <- function.field("name").optionalString
    yield AiTool.Call(
      AiTool.Call.Id.of(id.getOrElse(s"call_$index")),
      AiTool.Name.of(name.getOrElse("unknown")),
      AiTool.Call.Input.of(arguments)
    )

  private def stop(reason: String): AiStop = reason match
    case "stop"                          => AiStop.EndTurn
    case "length"                        => AiStop.MaxTokens
    case "tool_calls" | "function_calls" => AiStop.ToolUse
    case _                               => AiStop.Other

  private def choice(node: AnswerNode, index: Int): Either[String, AiTurn] =
    val _ = index
    val message = node.field("message")
    for
      _ <- node.anObject
      _ <- message.anObject
      content <- message.field("content").optionalString
      _ <- message.field("refusal").optionalString
      called <- orEmpty(message.field("tool_calls"), Vector.empty[AiTool.Call])(_.each(call))
      _ <- message.field("role").string
      finish <- node.field("finish_reason").string
      _ <- node.field("index").long
    yield AiTurn(content.map(AiTurn.Text.of), called, stop(finish), None, None)

  private def usage(node: AnswerNode): Either[String, AiUsage] =
    val completion = node.field("completion_tokens_details")
    val prompt = node.field("prompt_tokens_details")
    for
      _ <- node.anObject
      input <- node.field("prompt_tokens").long
      output <- node.field("completion_tokens").long
      _ <- node.field("total_tokens").long
      reasoning <- orEmpty(completion, Option.empty[Long])(_.field("reasoning_tokens").optionalLong)
      cached <- orEmpty(prompt, Option.empty[Long])(_.field("cached_tokens").optionalLong)
    yield AiUsage(
      input = AiUsage.Tokens.of(input),
      output = AiUsage.Tokens.of(output),
      cacheRead = AiUsage.Tokens.of(cached.getOrElse(0L)),
      cacheWrite = AiUsage.Tokens.of(0L),
      reasoning = AiUsage.Tokens.of(reasoning.getOrElse(0L))
    )

  private def response(node: AnswerNode): Either[String, AiTurn] =
    for
      _ <- node.anObject
      _ <- node.field("id").string
      choices <- node.field("choices").each(choice)
      _ <- node.field("created").long
      model <- node.field("model").string
      _ <- node.field("object").string
      spent <- usage(node.field("usage"))
    yield AiTurn(
      choices.headOption.flatMap(_.text),
      choices.headOption.fold(Vector.empty[AiTool.Call])(_.toolCalls),
      choices.headOption.fold(AiStop.EndTurn)(_.stop),
      Some(spent),
      Some(AiTurn.ServedBy.of(model))
    )
