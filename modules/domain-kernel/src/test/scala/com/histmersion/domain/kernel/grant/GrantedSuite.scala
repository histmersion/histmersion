package com.histmersion
package domain.kernel.grant

import domain.kernel.entity.Id
import domain.kernel.principal.{Principal, User}

import munit.FunSuite

import java.time.Instant

final class GrantedSuite extends FunSuite:
  private val owner = Principal.Person(Id.v7[User](Instant.EPOCH, Id.Random(high = 1L, low = 2L)))

  private def writer(using grant: Granted.SettingsWrite): Principal = grant.principal

  private def generic[P <: Permission](using grant: Granted[P]): Principal = grant.principal

  test("a contract suite mints a grant, and the grant carries its principal"):
    assertEquals(writer(using Granted.SettingsWrite(owner)), owner)
    assertEquals(generic(using Granted.InstanceRead(Principal.Anonymous)), Principal.Anonymous)

  test("a generic grant cannot stand in for the case a service requires"):
    val errors =
      compileErrors("val grant: Granted[Permission.SettingsWrite] = Granted.SettingsWrite(owner); writer(using grant)")
    assert(errors.contains("Found:"), errors)

  test("no new kind of grant can be declared outside its file"):
    val errors = compileErrors("new Granted[Permission.SettingsWrite](owner) {}")
    assert(errors.contains("sealed"), errors)

  test("a grant of one permission is no grant of another"):
    val errors = compileErrors("writer(using Granted.SettingsRead(owner))")
    assert(errors.contains("Found:"), errors)

  test("media grants retain their principal and a read grant cannot authorize a write"):
    assertEquals(Granted.MediaRead(owner).principal, owner)
    assertEquals(Granted.MediaWrite(owner).principal, owner)
    val errors = compileErrors("val grant: Granted.MediaWrite = Granted.MediaRead(owner)")
    assert(errors.contains("Found:"), errors)
