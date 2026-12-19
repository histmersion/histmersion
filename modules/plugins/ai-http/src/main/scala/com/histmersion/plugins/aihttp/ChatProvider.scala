package com.histmersion
package plugins.aihttp

import plugin.api.{AiCapabilities, AiFailure, AiHttp, AiProvider, AiTurn, Http}

import scala.language.experimental.captureChecking

final class ChatProvider(settings: ProviderSettings, val title: AiProvider.Title, keys: ChatProvider.Keys)
    extends AiProvider:
  override def capabilities: AiCapabilities = AiHttpPlugin.capabilities

  override def check(model: AiTurn.Request.Model): Either[AiFailure, Unit] =
    for
      _ <- settings.endpoint(ChatProvider.path)
      _ <- authorization
    yield ()

  def turn(request: AiTurn.Request, http: AiHttp^): Either[AiFailure, AiTurn] =
    for
      url <- settings.endpoint(ChatProvider.path)
      signed <- authorization
      answer <- http.post(
        url,
        Vector(
          Http.Header(Http.Header.Name("Authorization"), signed),
          Http.Header(Http.Header.Name("Content-Type"), Http.Header.Value.Plain(AiHttpPlugin.json))
        ),
        ChatRequest.of(request, settings.tools).body,
        settings.timeout
      )
      turn <- ChatAnswer(url, answer).turn
    yield turn

  private def authorization: Either[AiFailure, Http.Header.Value] =
    settings.key match
      case Some(key) => Right(Http.Header.Value.Bearer(key))
      case None      =>
        keys match
          case ChatProvider.Keys.Required => settings.keyed.map(Http.Header.Value.Bearer(_))
          case ChatProvider.Keys.Optional => Right(Http.Header.Value.Plain(Http.Header.Value.Text("Bearer none")))

object ChatProvider:
  enum Keys derives CanEqual:
    case Required, Optional

  private def path: String = "/chat/completions"
