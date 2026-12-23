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

  test("the bundled roles read: the key is the owner's, holding every permission; no one holds only the public one"):
    val found = roles(None).fold(problems => fail(problems.toString), identity)
    assertEquals(found.trusted, Roles.Holds.Every)
    assertEquals(found.anonymous, Roles.Holds.Listed(Set(Roles.Permission("instance.read"))))

  test("an anonymous role that reaches past the public operations keeps the server from starting"):
    assertEquals(
      roles(Some("histmersion.people.roles.anonymous = [\"instance.read\", \"research.read\"]")),
      Left(Vector(Roles.Problem.NotPublic(Roles.Permission("research.read"))))
    )
    assertEquals(
      roles(Some("histmersion.people.roles.anonymous = [\"*\"]")),
      Left(Vector(Roles.Problem.NotPublic(Roles.Permission.every)))
    )

  test("trusted-as names a role of the user's own"):
    val user = "histmersion.people.roles.editor = [\"settings.read\", \"settings.write\"]\n" +
      "histmersion.auth.trusted-as = editor"
    val found = roles(Some(user)).fold(problems => fail(problems.toString), identity)
    assertEquals(
      found.trusted,
      Roles.Holds.Listed(Set(Roles.Permission("settings.read"), Roles.Permission("settings.write")))
    )

  test("an explicit anonymous role may hold nothing at all"):
    val found = roles(Some("histmersion.people.roles.anonymous = []"))
      .fold(problems => fail(problems.toString), identity)
    assertEquals(found.anonymous, Roles.Holds.Listed(Set.empty))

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
