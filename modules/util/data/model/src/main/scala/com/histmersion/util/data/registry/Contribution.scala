package com.histmersion
package util.data.registry

import kernel.Newtype
import util.data.backup.Backup
import util.data.checks.Rule
import util.data.diagnostics.Figure
import util.data.exchange.{Entry, MergeRule}
import util.data.maintenance.{CacheSpec, Task}
import util.data.mirror.Export
import util.storage.{Key, Location}

import io.github.iltotore.iron.constraint.any.Pure

final case class Contribution(
    owner: Contribution.Owner,
    stores: Vector[Contribution.Store],
    tables: Vector[OwnedTable] = Vector.empty,
    backup: Backup.Share = Backup.Share.none,
    carried: Vector[Entry] = Vector.empty,
    mergeRules: Vector[MergeRule] = Vector.empty,
    mirror: Vector[Export] = Vector.empty,
    caches: Vector[CacheSpec] = Vector.empty,
    tasks: Vector[Task] = Vector.empty,
    checks: Vector[Rule] = Vector.empty,
    figures: Vector[Figure.Noun] = Vector.empty,
    figuresScope: Figure.Scope = Figure.Scope.Corpus,
    aliases: Vector[AliasFamily] = Vector.empty
) derives CanEqual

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
    object Name extends Newtype[String, Pure]:
      def cache(found: Key): Name = carry(s"cache:${unwrap(lift.carried(found))}")

    type Label = Label.T
    object Label extends Newtype[String, Pure]:
      def cache(found: Key): Label = carry(s"cache: ${unwrap(lift.carried(found))}")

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
