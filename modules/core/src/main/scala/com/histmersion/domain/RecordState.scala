package com.histmersion
package domain

import java.time.Instant

enum RecordState:
  case Live

  case Renamed(now: ItemKey)

  case MergedInto(ref: ItemRef)

  case Deleted(at: Instant)
