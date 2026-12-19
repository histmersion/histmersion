package com.histmersion
package plugins.aihttp

import plugin.api.{AiCapabilities, AiFailure, AiHttp, AiProvider, AiTurn, Http}

import scala.language.experimental.captureChecking

final class AnthropicProvider(settings: ProviderSettings) extends AiProvider:
  def title: AiProvider.Title = AiProvider.Title("Anthropic API")

  override def capabilities: AiCapabilities = AiHttpPlugin.capabilities

  override def check(model: AiTurn.Request.Model): Either[AiFailure, Unit] =
    for
      _ <- settings.endpoint(AnthropicProvider.path)
      _ <- settings.keyed
    yield ()

  def turn(request: AiTurn.Request, http: AiHttp^): Either[AiFailure, AiTurn] =
    for
      url <- settings.endpoint(AnthropicProvider.path)
      key <- settings.keyed
      body <- AnthropicRequest.of(request)
      _ <- Either.cond(
        request.answer.isEmpty || !AnthropicProvider.withoutStructuredOutput.contains(request.model.plain),
        (),
        AnthropicProvider.unstructured(request.model)
      )
      answer <- http.post(
        url,
        Vector(
          Http.Header(Http.Header.Name("x-api-key"), Http.Header.Value.Hidden(key)),
          Http.Header(Http.Header.Name("anthropic-version"), Http.Header.Value.Plain(AnthropicProvider.version)),
          Http.Header(Http.Header.Name("content-type"), Http.Header.Value.Plain(AiHttpPlugin.json))
        ),
        body.body,
        settings.timeout
      )
      turn <- AnthropicAnswer(url, answer).turn
    yield turn

object AnthropicProvider:
  private def path: String = "/v1/messages"

  private def version: Http.Header.Value.Text = Http.Header.Value.Text("2023-06-01")

  private def withoutStructuredOutput: Set[String] = Set(
    "claude-3-5-sonnet-20241022",
    "claude-3-5-sonnet-latest",
    "claude-3-5-haiku-20241022",
    "claude-3-5-haiku-latest",
    "claude-3-opus-20240229",
    "claude-3-sonnet-20240229",
    "claude-3-haiku-20240307",
    "claude-sonnet-4-20250514",
    "claude-opus-4-20250514"
  )

  private def unstructured(model: AiTurn.Request.Model): AiFailure =
    AiFailure.Unsupported(
      AiFailure.Reason.of(
        s"Model '${model.plain}' does not support structured output. Structured output is only supported by " +
          "Claude 4.1+ models (e.g., claude-sonnet-4-5, claude-opus-4-1-20250805)."
      )
    )
