package com.histmersion
package config.settings

import util.settings.Roles

import munit.FunSuite

final class RolesConfigSuite extends FunSuite:
  private val reference: String =
    String(getClass.getClassLoader.getResourceAsStream("reference.conf").readAllBytes(), "UTF-8")

  private def known: Set[Roles.Permission] =
    Set(
      Roles.Permission("instance.read"),
      Roles.Permission("settings.read"),
      Roles.Permission("settings.write"),
      Roles.Permission("research.read"),
      Roles.Permission("research.write"),
      Roles.Permission("library.read"),
      Roles.Permission("catalogue.read")
    )

  private def roles(user: Option[String]): Either[Vector[Roles.Problem], Roles] =
    val layers = Layers
      .of(reference, Layers.UserFile(path = None, text = user), Map.empty)
      .fold(problem => fail(problem.toString), identity)
    RolesConfig
      .roles(layers, ReferenceConf.of(reference).catalogue, known)
      .left
      .map(_.toVector.collect { case problem: Roles.Problem => problem })

  test("the bundled roles read: a trusted request is the owner, holding every permission"):
    val found = roles(None).fold(problems => fail(problems.toString), identity)
    assertEquals(found.trusted, Roles.Holds.Every)
    assertEquals(
      found.anonymous,
      Roles.Holds.Listed(Set(Roles.Permission("instance.read"), Roles.Permission("research.read")))
    )

  test("trusted-as names a role of the user's own"):
    val user = "histmersion.people.roles.editor = [\"settings.read\", \"settings.write\"]\n" +
      "histmersion.auth.trusted-as = editor"
    val found = roles(Some(user)).fold(problems => fail(problems.toString), identity)
    assertEquals(
      found.trusted,
      Roles.Holds.Listed(Set(Roles.Permission("settings.read"), Roles.Permission("settings.write")))
    )

  test("an explicit anonymous role replaces the bundled research read permission"):
    val found = roles(Some("histmersion.people.roles.anonymous = [\"instance.read\"]"))
      .fold(problems => fail(problems.toString), identity)
    assertEquals(found.anonymous, Roles.Holds.Listed(Set(Roles.Permission("instance.read"))))

  test("a role that names an unknown permission, or a trusted-as no role has, keeps the server from starting"):
    val user = "histmersion.people.roles.reader = [\"settings.burn\"]\nhistmersion.auth.trusted-as = nobody"
    assertEquals(
      roles(Some(user)),
      Left(
        Vector(
          Roles.Problem.MissingRole(Roles.Name("nobody")),
          Roles.Problem.UnknownPermission(Roles.Name("reader"), Roles.Permission("settings.burn"))
        )
      )
    )
