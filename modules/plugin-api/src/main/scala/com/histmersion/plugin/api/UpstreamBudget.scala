package com.histmersion
package plugin.api

import scala.caps.SharedCapability
import scala.language.experimental.safe

/** A metered upstream's budget, owned by the host and shared with its other callers, including candidate search. The
  * host keeps spending and upstream backoff across plugin generations, reloads and restarts. A plugin never constructs
  * a budget or resets its counters. An upstream the host does not supply is withheld, never unlimited.
  */
trait UpstreamBudget extends SharedCapability:
  /** Reserves one call before it is sent. The host may wait for its slot; `Left` sends nothing and spends nothing. A
    * reservation is spent even if the request fails, because the upstream may have received it.
    */
  def take(purpose: UpstreamBudget.Purpose): Either[Plugin.Failure, Unit]

  /** Reports the reserved call's answer exactly once, including failures. Successful answers carry the upstream's rate
    * headers; a `RateLimited` failure carries its `Retry-After`. The host persists any resulting backoff.
    */
  def observe(answer: Either[Plugin.Failure, Http.Answer]): Unit

object UpstreamBudget:
  type Upstream = Upstream.T
  object Upstream extends Plugin.Value[String]

  enum Purpose derives CanEqual:
    case Lookup, Search, Download

  /** The host's shared budgets, resolved by upstream name. A lender lives with the host, beyond any one fetch or plugin
    * generation; its budgets use the host's limits and persistence.
    */
  trait Lender extends SharedCapability:
    def budget(upstream: Upstream): UpstreamBudget

  object Lender:
    /** A host that supplies no upstream budgets. */
    def withheld: Lender = new Lender:
      def budget(upstream: Upstream): UpstreamBudget = UpstreamBudget.withheld

  /** Used when the host has not configured this upstream's budget. It refuses every reservation. */
  def withheld: UpstreamBudget = new UpstreamBudget:
    def take(purpose: Purpose): Either[Plugin.Failure, Unit] =
      Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted))

    def observe(answer: Either[Plugin.Failure, Http.Answer]): Unit = ()
