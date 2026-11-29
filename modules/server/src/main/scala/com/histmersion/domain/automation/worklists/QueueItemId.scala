package com.histmersion
package domain.automation.worklists

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.any.Pure

type QueueItemId = QueueItemId.T

object QueueItemId extends Newtype[Int, Pure]:
  extension (id: QueueItemId) def next: QueueItemId = QueueItemId(id.value + 1)
