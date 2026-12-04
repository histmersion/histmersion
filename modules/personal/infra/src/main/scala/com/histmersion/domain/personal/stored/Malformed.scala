package com.histmersion.domain.personal.stored

import com.histmersion.util.database.Schema

enum Malformed derives CanEqual:
  case UnknownKind, MissingKey, MissingPoint, MissingPeriod, HalfPoint, HalfPeriod, EndsBeforeStart, NotAnItem,
    UnreadableCreator

  def column: Schema.Column = this match
    case UnknownKind | NotAnItem                      => Schema.Column("target_kind")
    case MissingKey                                   => Schema.Column("target_id")
    case MissingPoint | HalfPoint                     => Schema.Column("lat")
    case MissingPeriod | HalfPeriod | EndsBeforeStart => Schema.Column("period_start")
    case UnreadableCreator                            => Schema.Column("creator")
