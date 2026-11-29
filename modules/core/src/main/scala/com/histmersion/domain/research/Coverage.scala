package com.histmersion
package domain.research

import com.histmersion.domain.library.Citekey
import io.github.iltotore.iron.constraint.any.Pure

object Coverage:

  type Rationale = Rationale.T
  object Rationale extends Newtype[String, Pure]

  final case class Edge(from: Citekey, kind: Edge.Kind, to: Citekey)

  object Edge:
    export domain.library.Edge.Kind.Wire as Kind
