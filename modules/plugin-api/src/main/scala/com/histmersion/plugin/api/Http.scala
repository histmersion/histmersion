package com.histmersion
package plugin.api

import scala.caps.SharedCapability
import scala.language.experimental.safe

/** The host's HTTP client as a plugin sees it, limited to the hosts of the plugin's manifest grants. Every request goes
  * out under the host's outbound policy (its User-Agent, its timeouts, `Retry-After` honoured); a request to a host the
  * manifest does not name is refused as `Broken(Ungranted)` without being sent. Calls block the calling thread.
  */
trait Http extends SharedCapability:
  /** One GET. A 2xx answer is `Right`; 404 and 410 are `NotFound`, 429 and 503 with `Retry-After` `RateLimited`, a 401,
    * 402 or 403 or a bot challenge `Refused`, anything else and no answer at all `Unreachable`.
    */
  def get(url: Http.Url, headers: Vector[Http.Header]): Either[Plugin.Failure, Http.Answer]

object Http:
  type Url = Url.T
  object Url extends Plugin.Value[String]

  final case class Header(name: Header.Name, value: Header.Value)

  object Header:
    type Name = Name.T
    object Name extends Plugin.Value[String]

    enum Value derives CanEqual:
      case Plain(text: Value.Text)

      /** The value of one of the plugin's credentials, filled in by the host as the request leaves. */
      case Hidden(credential: Credential)
      case Bearer(credential: Credential)

    object Value:
      type Text = Text.T
      object Text extends Plugin.Value[String]

  /** A 2xx answer as it came; its header names are in lower case, with the first value of each. */
  final case class Answer(status: Answer.Status, headers: Map[Header.Name, Header.Value.Text], body: Answer.Body)

  object Answer:
    type Status = Status.T
    object Status extends Plugin.Value[Int]

    type Body = Body.T
    object Body extends Plugin.Value[IArray[Byte]]
