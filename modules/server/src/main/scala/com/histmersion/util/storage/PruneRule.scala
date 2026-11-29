package com.histmersion
package util.storage

import com.histmersion.ByteCount

import java.time.Instant

enum PruneRule:
  case LeastRecentlyUsed(keep: ByteCount)

  case OlderThan(cutoff: Instant)
