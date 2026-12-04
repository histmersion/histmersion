package com.histmersion.domain.personal

import com.histmersion.domain.kernel.entity.Id
import com.histmersion.util.identity.Origin

final case class ReadMark(
    id: Id[ReadMark],
    owner: Personal.Owner,
    item: Target.Item,
    shown: Option[Target.Label],
    read: Option[Personal.Time],
    opened: Option[Personal.Time],
    origin: Id[Origin],
    created: Personal.Time,
    updated: Personal.Time
)
