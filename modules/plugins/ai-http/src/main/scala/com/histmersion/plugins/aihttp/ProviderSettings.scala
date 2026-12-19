package com.histmersion
package plugins.aihttp

import plugin.api.{AiFailure, AiHttp, Credential, Http, Plugin, Settings, Uri}

import scala.language.experimental.captureChecking

final case class ProviderSettings(
    provider: ProviderSettings.Provider,
    baseUrl: Settings.Text,
    key: Option[Credential],
    tools: ProviderSettings.ToolSchemas,
    timeout: AiHttp.TimeoutSeconds
):
  def endpoint(path: String): Either[AiFailure, Http.Url] =
    val text = baseUrl.plain.trim
    Uri
      .parse(text)
      .filter(uri => uri.scheme.exists(scheme => scheme == "http" || scheme == "https") && uri.host.isDefined)
      .map(_ => Http.Url.of(text.stripSuffix("/") + path))
      .toRight(
        AiFailure.Unusable(provider.setting("base-url"), AiFailure.Reason("is not an http or https URL with a host"))
      )

  def keyed: Either[AiFailure, Credential] = key.toRight(AiFailure.Unset(provider.setting("api-key")))

object ProviderSettings:
  type Provider = Provider.T
  object Provider extends Plugin.Value[String]:
    extension (provider: Provider)
      def setting(name: String): Settings.Key = Settings.Key.of(s"agents.providers.${provider.plain}.$name")

  enum ToolSchemas derives CanEqual:
    case Strict, AsGiven

  def read(settings: Settings, provider: Provider): Either[Plugin.Failure, ProviderSettings] =
    for
      baseUrl <- required(settings.text(provider.setting("base-url")), provider.setting("base-url"))
      key <- settings.credential(provider.setting("api-key"))
      strict <- settings.flag(provider.setting("strict-tools"))
      seconds <- required(settings.number(provider.setting("timeout-seconds")), provider.setting("timeout-seconds"))
    yield ProviderSettings(
      provider,
      baseUrl,
      key,
      if strict.exists(_.plain) then ToolSchemas.Strict else ToolSchemas.AsGiven,
      AiHttp.TimeoutSeconds.of(seconds.plain.max(1L))
    )

  private def required[A](read: Either[Plugin.Failure, Option[A]], key: Settings.Key): Either[Plugin.Failure, A] =
    read.flatMap(_.toRight(Plugin.Failure.Invalid(Plugin.Failure.Field.of(key.plain))))
