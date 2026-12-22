package com.histmersion
package plugin.api

import scala.caps.SharedCapability
import scala.language.experimental.safe

/** The host's clock and wait, lent so a plugin keeps a polite interval between its requests without a clock or a sleep
  * of its own. The host keeps one pacing per plugin for its whole generation, shared by every call into that plugin on
  * every thread; the testkit lends a virtual one that only counts the waits.
  */
trait Pacing extends SharedCapability:
  /** Holds the calling thread while `key` (usually an upstream host) may not be asked again: admission comes at least
    * `interval` milliseconds after the previous admission of the same key, and the next slot is reserved before the
    * wait, so a request to another key is never held up by this one. A zero or negative interval admits at once.
    * Answers how long the call waited, in milliseconds. The wait counts against the guard's time budget of the call in
    * progress; an overrun interrupts it.
    */
  def await(key: Pacing.Key, interval: Pacing.Interval): Pacing.Waited

object Pacing:
  type Key = Key.T
  object Key extends Plugin.Value[String]

  /** Milliseconds. */
  type Interval = Interval.T
  object Interval extends Plugin.Value[Long]

  /** Milliseconds. */
  type Waited = Waited.T
  object Waited extends Plugin.Value[Long]
