package com.histmersion
package util.identity

import domain.kernel.entity.Id
import kernel.Newtype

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
  object Name extends Newtype[String, Pure]:
    def listed: Ordering[Name] = Ordering.fromLessThan((left, right) =>
      val a = unwrap(left).codePoints().iterator()
      val b = unwrap(right).codePoints().iterator()
      var result = 0
      while result == 0 && a.hasNext && b.hasNext do result = Integer.compare(a.nextInt(), b.nextInt())
      if result != 0 then result < 0 else !a.hasNext && b.hasNext
    )

  final case class Removed(name: Name, record: Id[Record], origin: Id[Origin], deleted: Record.Time) derives CanEqual
