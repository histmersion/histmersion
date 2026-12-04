package com.histmersion.domain.personal.stored

enum Malformed derives CanEqual:
  case UnknownKind, MissingKey, MissingPoint, MissingPeriod, HalfPoint, HalfPeriod, EndsBeforeStart, NotAnItem,
    UnreadableCreator
