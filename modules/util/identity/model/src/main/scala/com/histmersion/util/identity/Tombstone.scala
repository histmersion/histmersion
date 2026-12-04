package com.histmersion.util.identity

import com.histmersion.domain.kernel.entity.Id

final case class Tombstone(record: Id[Record], kind: Record.Kind, origin: Id[Origin], deleted: Record.Time)
    derives CanEqual
