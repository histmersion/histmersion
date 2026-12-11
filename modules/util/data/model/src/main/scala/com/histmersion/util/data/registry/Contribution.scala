package com.histmersion
package util.data.registry

import com.histmersion.kernel.Newtype
import com.histmersion.util.storage.{Key, Location}
import io.github.iltotore.iron.constraint.any.Pure

final case class Contribution(owner: Contribution.Owner, stores: Vector[Contribution.Store]) derives CanEqual

object Contribution:
  type Owner = Owner.T
  object Owner extends Newtype[String, Pure]

  final case class Store(
      location: Location,
      name: Store.Name,
      label: Store.Label,
      group: Store.Group,
      shrink: Option[Store.Advice],
      files: Vector[Store.File],
      caches: Vector[Cache]
  ) derives CanEqual

  object Store:
    type Name = Name.T
    object Name extends Newtype[String, Pure]

    type Label = Label.T
    object Label extends Newtype[String, Pure]

    type Group = Group.T
    object Group extends Newtype[String, Pure]

    type Advice = Advice.T
    object Advice extends Newtype[String, Pure]

    final case class File(key: Key, label: File.Label, unfinished: Option[Key]) derives CanEqual

    object File:
      type Label = Label.T
      object Label extends Newtype[String, Pure]

  final case class Cache(name: Cache.Name, label: Cache.Label, key: Key) derives CanEqual

  object Cache:
    type Name = Name.T
    object Name extends Newtype[String, Pure]

    type Label = Label.T
    object Label extends Newtype[String, Pure]
