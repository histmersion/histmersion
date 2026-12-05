package com.histmersion.util.jobs.stored

import com.histmersion.util.jobs.verified.Stage
import java.util.Locale

enum StoredStage(val stage: Stage):
  case Queued extends StoredStage(Stage.Queued)
  case Running extends StoredStage(Stage.Running)
  case Paused extends StoredStage(Stage.Paused)
  case Done extends StoredStage(Stage.Done)
  case Failed extends StoredStage(Stage.Failed)
  case Cancelled extends StoredStage(Stage.Cancelled)

  def wire: String = toString.toLowerCase(Locale.ROOT)

object StoredStage:
  def read(status: String): Option[StoredStage] = values.find(stored => stored.wire == status)
