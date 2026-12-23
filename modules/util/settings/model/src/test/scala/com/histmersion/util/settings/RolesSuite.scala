package com.histmersion.util.settings

import com.histmersion.domain.kernel.problem.Outcome
import munit.FunSuite

final class RolesSuite extends FunSuite:
  private def read: Roles.Permission = Roles.Permission("instance.read")
  private def write: Roles.Permission = Roles.Permission("settings.write")
  private def known: Set[Roles.Permission] = Set(read, write)
  private def owner: Roles.Name = Roles.Name("owner")
  private def reader: Roles.Name = Roles.Name("reader")

  private def written: Map[Roles.Name, Vector[Roles.Permission]] = Map(
    owner -> Vector(Roles.Permission.every),
    reader -> Vector(read),
    Roles.anonymousRole -> Vector.empty
  )

  test("trusted-as and anonymous name the roles a trusted and an anonymous request hold"):
    val roles = Roles.of(written, trustedAs = reader, known = known).fold(problems => fail(problems.toString), identity)
    assertEquals(roles.trusted.among(known), Set(read))
    assertEquals(roles.anonymous.among(known), Set.empty[Roles.Permission])

  test("\"*\" holds every permission"):
    val roles = Roles.of(written, trustedAs = owner, known = known).fold(problems => fail(problems.toString), identity)
    assertEquals(roles.trusted, Roles.Holds.Every)
    assertEquals(roles.trusted.among(known), known)

  test("a missing trusted-as or anonymous role and every unknown permission are refused together"):
    val found = Roles.of(
      Map(reader -> Vector(read, Roles.Permission("sources.burn"))),
      trustedAs = owner,
      known = known
    )
    assertEquals(
      found.left.map(_.toVector),
      Left(
        Vector(
          Roles.Problem.MissingRole(owner),
          Roles.Problem.MissingRole(Roles.anonymousRole),
          Roles.Problem.UnknownPermission(reader, Roles.Permission("sources.burn"))
        )
      )
    )
    assertEquals(found.left.map(_.toVector.map(_.outcome).distinct), Left(Vector(Outcome.Usage)))

  test("no one holds only public permissions, and only the key's role may name settings.admin"):
    val admin = Roles.admin
    val found = Roles.of(
      Map(
        owner -> Vector(admin),
        reader -> Vector(read, admin),
        Roles.anonymousRole -> Vector(read, write)
      ),
      trustedAs = owner,
      known = known + admin
    )
    assertEquals(
      found.left.map(_.toVector),
      Left(Vector(Roles.Problem.NotPublic(write), Roles.Problem.AdminBeyondKey(reader)))
    )
