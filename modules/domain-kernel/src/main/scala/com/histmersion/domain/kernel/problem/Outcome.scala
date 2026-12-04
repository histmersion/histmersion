package com.histmersion.domain.kernel.problem

enum Outcome derives CanEqual:
  case Usage, Refused, Unreachable, NotFound, Conflict, Unavailable, Fault, Unknown
