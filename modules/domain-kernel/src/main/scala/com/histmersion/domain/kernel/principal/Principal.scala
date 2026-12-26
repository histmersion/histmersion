package com.histmersion
package domain.kernel.principal

import domain.kernel.entity.Id

enum Principal derives CanEqual:
  case Person(user: Id[User])
  case Local
  case Delegated
  case Anonymous
  case System(role: SystemRole)
