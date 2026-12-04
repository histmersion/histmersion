package com.histmersion.util.identity

import com.histmersion.domain.kernel.entity.Id
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

final case class Alias(
    retired: Id[Record],
    current: Id[Record],
    kind: Record.Kind,
    merge: Option[Id[Alias.Merge]],
    created: Record.Time
) derives CanEqual

object Alias:
  sealed trait Merge

  type Name = Name.T
  object Name extends Newtype[String, Pure]

  final case class Removed(name: Name, record: Id[Record], origin: Id[Origin], deleted: Record.Time) derives CanEqual
