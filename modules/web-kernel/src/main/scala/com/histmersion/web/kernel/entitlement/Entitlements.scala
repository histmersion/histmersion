package com.histmersion.web.kernel.entitlement

import com.histmersion.api.kernel.operation.Permission

final class Entitlements private (held: Set[Permission.Name]):
  def allowed[P <: Permission](using named: Permission.Named[P]): Option[Allowed[P]] =
    Option.when(held.contains(named.name))(new Allowed[P]())

  def names: Vector[Permission.Name] = Permission.Named.all.filter(held.contains)

object Entitlements:
  def none: Entitlements = new Entitlements(Set.empty)

  def of(names: Seq[Permission.Name]): Entitlements = new Entitlements(names.toSet)
