package com.histmersion.operations.grant

import com.histmersion.api.kernel.operation.Permission
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.{Principal, User}
import com.histmersion.domain.kernel.problem.Outcome
import java.time.Instant
import munit.FunSuite

final class AuthorizerSuite extends FunSuite:
  private val owner = Principal.Person(Id.v7[User](Instant.EPOCH, Id.Random(high = 1L, low = 2L)))

  private val readers = new Authorizer.Policy:
    def permits(principal: Principal): Set[Grant.Name] = principal match
      case Principal.Person(_) | Principal.Local => Set(Grant.InstanceRead.name, Grant.SettingsRead.name)
      case Principal.Anonymous                   => Set(Grant.InstanceRead.name)
      case Principal.System(_)                   => Set.empty

  private val authorizer = Authorizer(readers)

  private def reader(using grant: Granted.SettingsRead): Principal = grant.principal

  private def writer(using grant: Granted.SettingsWrite): Principal = grant.principal

  test("a permitted principal's work runs with a grant naming that principal"):
    assertEquals(authorizer.lend(Grant.SettingsRead, owner)(reader), Right(owner))

  test("a principal without the permission is refused, and the work does not run"):
    val refused = authorizer.lend(Grant.SettingsWrite, owner)(writer)
    assertEquals(
      refused.left.map(_.toVector),
      Left(Vector(Grant.Problem.NotPermitted(owner, Grant.SettingsWrite.name)))
    )
    assertEquals(refused.left.map(_.head.outcome), Left(Outcome.Refused))

  test("a grant lends only its own case"):
    val errors = compileErrors("authorizer.lend(Grant.SettingsRead, owner)(writer)")
    assert(errors.contains("No given instance"), errors)

  test("the permitted grants are the policy's, in the registry's order"):
    assertEquals(authorizer.permitted(Principal.Anonymous), Vector(Grant.InstanceRead))
    assertEquals(authorizer.permitted(owner), Vector(Grant.InstanceRead, Grant.SettingsRead))

  test("the permitted grants are named as the wire names the operations' permissions"):
    assertEquals(authorizer.permissions(Principal.Anonymous), Set(Permission.Name("instance.read")))
    assertEquals(
      authorizer.permissions(owner),
      Set(Permission.Name("instance.read"), Permission.Name("settings.read"))
    )
    assertEquals(
      Grant.all.map(grant => Permission.Name.lift.rewrapped(grant.name)),
      Permission.Named.all
    )

  test("every grant names a distinct permission and mints a case of its own"):
    assertEquals(Grant.all.map(_.name).distinct.length, Grant.all.length)
    assertEquals(Grant.all.map(_.minted(owner).getClass.getName).distinct.length, Grant.all.length)
