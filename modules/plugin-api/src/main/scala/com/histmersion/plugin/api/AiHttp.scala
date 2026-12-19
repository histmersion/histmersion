package com.histmersion
package plugin.api

import scala.caps.SharedCapability
import scala.language.experimental.safe

/** The host's client for one model call, lent for that call only. HTTP/1.1 under the host's User-Agent; a request to a
  * host outside the plugin's granted endpoints (its manifest's hosts and the hosts of the URLs its `endpoints` settings
  * name) is [[AiFailure.Ungranted]] and is not sent. A key travels as a [[Http.Header.Value.Hidden]] or
  * [[Http.Header.Value.Bearer]] credential the host fills in as the request leaves; nothing sent or received is logged.
  * Any status is an answer for the provider to read; only no answer is a `Left`. Calls block the calling thread for at
  * most `timeout` seconds after the connection is made.
  */
trait AiHttp extends SharedCapability:
  def post(
      url: Http.Url,
      headers: Vector[Http.Header],
      body: AiHttp.Body,
      timeout: AiHttp.TimeoutSeconds
  ): Either[AiFailure, AiHttp.Answer]

object AiHttp:
  type Body = Body.T
  object Body extends Plugin.Value[String]

  type TimeoutSeconds = TimeoutSeconds.T
  object TimeoutSeconds extends Plugin.Value[Long]

  /** The answer as it came, its body decoded as UTF-8; header names in lower case, the first value of each. */
  final case class Answer(status: Answer.Status, headers: Map[Http.Header.Name, Http.Header.Value.Text], body: Body)

  object Answer:
    type Status = Status.T
    object Status extends Plugin.Value[Int]
