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

  /** The models the upstream serves, for the person choosing one; empty when the provider cannot list them. The host
    * lends `http` for this call only, as for a turn; a provider that lists from its own settings sends nothing.
    */
  def models(http: AiHttp^): Either[AiFailure, Vector[AiTurn.Request.Model]] =
    val _ = http
    Right(Vector.empty)

  /** What the provider finds when it checks itself for `agent doctor`, one entry per check, in the order to show them.
    * Under [[AiCheck.Reach.Offline]] it sends nothing; under `Online` it may ask the upstream through `http`. A detail
    * never shows a credential.
    */
  def doctor(reach: AiCheck.Reach, http: AiHttp^): Vector[AiCheck] =
    val _ = (reach, http)
    Vector.empty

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
