package com.histmersion
package util.identity

import util.database.SharedState

final class InMemoryRecordServiceSuite extends RecordServiceContract:
  protected def withService[A](kept: RecordServiceContract.Kept)(use: RecordService => A): A =
    use(RecordService.InMemory(SharedState(Record.Fates(kept.redirects.toMap, kept.tombstones.toMap))))
