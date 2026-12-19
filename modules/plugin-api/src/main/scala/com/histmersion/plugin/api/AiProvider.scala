package com.histmersion
package plugin.api

import scala.language.experimental.safe

/** One AI provider over HTTP: a model call answers one turn of an agent step's conversation. The host keeps the tools,
  * the loop, the answer's decoding and every budget; the provider only turns a request into its upstream's wire and the
  * answer back. Called from many runs at once: keep no state between calls.
  */
trait AiProvider:
  def title: AiProvider.Title
  def description: AiProvider.Description = AiProvider.Description("")
  def capabilities: AiCapabilities = AiCapabilities.default

  /** Whether a call for `model` could be sent now (a key configured, a base URL readable). Asked before a model is
    * chosen, so a chain passes over a provider that cannot run, with the reason. Sends nothing.
    */
  def check(model: AiTurn.Request.Model): Either[AiFailure, Unit] =
    val _ = model
    Right(())

  /** One model call. The host lends `http` for this call only, limited to the plugin's granted endpoints; it answers an
    * HTTP error status as a response for the provider to read. The provider's plan reporting its own limit is
    * [[AiFailure.Limited]]: the host asks the chain's next model meanwhile.
    */
  def turn(request: AiTurn.Request, http: AiHttp^): Either[AiFailure, AiTurn]

object AiProvider:
  type Title = Title.T
  object Title extends Plugin.Value[String]

  type Description = Description.T
  object Description extends Plugin.Value[String]
