package com.histmersion
package domain.automation.verified.lifecycle

import stainless.lang.StaticChecks.*

enum Replay:
  case Fresh, Reuse, Reordered, Unreadable

object Replay:
  final case class Found(present: Boolean, finished: Boolean, sameName: Boolean, readable: Boolean)

  def of(found: Found): Replay = {
    if !found.present || !found.finished then Replay.Fresh
    else if !found.sameName then Replay.Reordered
    else if !found.readable then Replay.Unreadable
    else Replay.Reuse
  }.ensuring(result =>
    reuses(result) == (found.present && found.finished && found.sameName && found.readable) &&
      (!refuses(result) || found.present && found.finished)
  )

  private[lifecycle] def reuses(replay: Replay): Boolean = replay match
    case Replay.Reuse                                        => true
    case Replay.Fresh | Replay.Reordered | Replay.Unreadable => false

  private[lifecycle] def refuses(replay: Replay): Boolean = replay match
    case Replay.Reordered | Replay.Unreadable => true
    case Replay.Fresh | Replay.Reuse          => false

  def neverUnfinished(found: Found): Boolean = {
    found.present && found.finished || !reuses(of(found))
  }.ensuring(result => result)

  def neverRenamed(found: Found): Boolean = {
    found.sameName || !reuses(of(found))
  }.ensuring(result => result)
