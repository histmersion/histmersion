package com.histmersion
package util.identity

import com.histmersion.util.database.given
import com.augustnagro.magnum.DbCodec

import java.util.UUID
import com.histmersion.util.database.NewtypeColumns.given
import io.github.iltotore.iron.constraint.any.Pure

final private[identity] case class BTombstoneRow(
    uid: UUID,
    kind: BTombstoneRow.Kind,
    origin: UUID,
    deletedAt: BTombstoneRow.DeletedAt
) derives DbCodec

private[identity] object BTombstoneRow:
  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]
  type DeletedAt = DeletedAt.T
  object DeletedAt extends Newtype[String, Pure]
