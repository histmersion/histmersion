package com.histmersion.util.identity

import java.util.concurrent.atomic.AtomicReference

final class InMemoryRecordServiceSuite extends RecordServiceContract:
  protected def withService[A](kept: RecordServiceContract.Kept)(use: RecordService => A): A =
    use(RecordService.InMemory(AtomicReference(Record.Fates(kept.redirects.toMap, kept.tombstones.toMap))))
