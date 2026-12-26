package com.histmersion
package plugin.api

import scala.language.experimental.safe

/** Why a provider gives no turn. A value, never an exception: the host turns each case into its own problem, names the
  * model beside it unless the provider's failures are verbatim, and pauses the run, except for [[Limited]], after which
  * the chain's next model is asked.
  */
enum AiFailure derives CanEqual:
  /** A setting the call needs is empty: the key the hosted API asks for. */
  case Unset(setting: Settings.Key)

  /** A setting cannot be used as it is written: a base URL that is no URL. */
  case Unusable(setting: Settings.Key, reason: AiFailure.Reason)

  /** The model cannot do what the step asks of it (an answer schema for a model without structured output). */
  case Unsupported(reason: AiFailure.Reason)

  /** The upstream answered with an error status; `said` is what it said, its error's message when it gave one. */
  case Answered(url: Http.Url, status: AiHttp.Answer.Status, said: AiFailure.Reason)

  /** The upstream answered, but not in the shape the provider reads. */
  case Unreadable(url: Http.Url, reason: AiFailure.Reason)

  /** No answer at all: no connection, a URL the host cannot send to, no answer within the call's time. */
  case Unreachable(url: Http.Url, reason: AiFailure.Reason)

  /** The URL is outside the plugin's granted endpoints: nothing was sent. */
  case Ungranted(url: Http.Url)

  /** The provider's plan reports its own usage limit; `retryAfter` is what it said, in seconds, when it said. */
  case Limited(retryAfter: Option[Plugin.Failure.Seconds])

  /** The provider's plan reports its own usage limit and when it resets, in seconds since the epoch. */
  case LimitedUntil(resetsAt: AiFailure.EpochSeconds)

  /** The `command` setting names a program the plugin's `commands` grant does not list: nothing was started. */
  case UngrantedCommand(command: Settings.Key)

  /** The program the `command` setting names could not be started, or wrote more than the host reads. */
  case Unlaunched(command: Settings.Key, reason: AiFailure.Reason)

  /** The program did not finish within its time and was killed with every process it started. */
  case Overran(command: Settings.Key, seconds: Plugin.Failure.Seconds)

  /** The call failed as `failure` says, yet the upstream billed it: `spent` is the usage its answer reported. The host
    * treats the call as `failure` and counts `spent` against the run's budgets and the spending caps. Since generation 25.
    */
  case Charged(failure: AiFailure, spent: AiUsage)

object AiFailure:
  type Reason = Reason.T
  object Reason extends Plugin.Value[String]

  type EpochSeconds = EpochSeconds.T
  object EpochSeconds extends Plugin.Value[Long]
