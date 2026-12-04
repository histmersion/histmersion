package com.histmersion.domain.kernel.grant

import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.principal.{Principal, User}
import java.time.Instant
import munit.FunSuite

final class GrantedSuite extends FunSuite:
  private val owner = Principal.Person(Id.v7[User](Instant.EPOCH, Id.Random(high = 1L, low = 2L)))

  private def writer(using grant: Granted.SettingsWrite): Principal = grant.principal

  private def generic[P <: Permission](using grant: Granted[P]): Principal = grant.principal

  test("a contract suite mints a grant, and the grant carries its principal"):
    assertEquals(writer(using Granted.SettingsWrite(owner)), owner)
    assertEquals(generic(using Granted.InstanceRead(Principal.Anonymous)), Principal.Anonymous)

  test("a cast from another permission's grant fails where a service names the case"):
    val read: Granted[Permission.SettingsRead] = Granted.SettingsRead(owner)
    val forged = read.asInstanceOf[Granted[Permission.SettingsWrite]]
    assertEquals(generic(using forged), owner)
    intercept[ClassCastException](writer(using forged.asInstanceOf[Granted.SettingsWrite]))

  test("no new kind of grant can be declared outside its file"):
    val errors = compileErrors("new Granted[Permission.SettingsWrite](owner) {}")
    assert(errors.contains("sealed"), errors)

  test("a grant of one permission is no grant of another"):
    val errors = compileErrors("writer(using Granted.SettingsRead(owner))")
    assert(errors.contains("Found:"), errors)
