package com.histmersion
package domain.library.citations

import com.augustnagro.magnum.*
import com.histmersion.util.database.NewtypeColumns.given
import io.github.iltotore.iron.constraint.any.Pure

final private[citations] case class GraphEdgeRow(src: GraphEdgeRow.Src, dst: GraphEdgeRow.Dst, kind: GraphEdgeRow.Kind)
    derives DbCodec

private[citations] object GraphEdgeRow:
  type Src = Src.T
  object Src extends Newtype[String, Pure]
  type Dst = Dst.T
  object Dst extends Newtype[String, Pure]
  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]
