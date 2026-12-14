package com.histmersion
package domain.library.ingest

import domain.kernel.problem.Problems

final class AcquisitionItems(items: QueueItemService) extends Ingest.Queue.Items:
  def check(item: Ingest.Item): Either[Problems, Unit] = items.check(item)
