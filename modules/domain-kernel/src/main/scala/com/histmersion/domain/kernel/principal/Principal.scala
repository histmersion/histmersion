package com.histmersion.domain.kernel.principal

import com.histmersion.domain.kernel.entity.Id

enum Principal derives CanEqual:
  case Person(user: Id[User])
  case Local
  case Anonymous
