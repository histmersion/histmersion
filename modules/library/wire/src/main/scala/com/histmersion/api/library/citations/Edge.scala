package com.histmersion.api.library.citations

import com.histmersion.kernel.Newtype
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

object Edge:
  export com.histmersion.api.library.citations.Outgoing as Input

  enum Kind derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("references") case References
    @named("challenges") case Challenges
    @named("refutes") case Refutes
    @named("updates") case Updates
    @named("superseded_by") case SupersededBy
    @named("supersedes") case Supersedes
    @named("confirms") case Confirms
    @named("cites") case Cites
    @named("foundational_for") case FoundationalFor
    @named("compilation_of") case CompilationOf
    @named("review_of") case ReviewOf
    @named("verifies") case Verifies

  enum Direction derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("in") case In
    @named("out") case Out

  type Name = Name.T
  object Name extends Newtype[String, Pure]
