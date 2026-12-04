package com.histmersion
package domain.library.sources

import com.augustnagro.magnum.*
import com.histmersion.util.database.NewtypeColumns.given
import io.github.iltotore.iron.constraint.any.Pure

final private[sources] case class EdgeRow(src: EdgeRow.Src, dst: EdgeRow.Dst, kind: EdgeRow.Kind) derives DbCodec

private[sources] object EdgeRow:
  type Src = Src.T
  object Src extends Newtype[String, Pure]
  type Dst = Dst.T
  object Dst extends Newtype[String, Pure]
  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]
