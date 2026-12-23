package com.histmersion.config.settings

import com.histmersion.util.settings.{Access, Forwarding, Setting}
import munit.FunSuite

final class AccessConfigSuite extends FunSuite:
  private val reference = String(getClass.getClassLoader.getResourceAsStream("reference.conf").readAllBytes(), "UTF-8")

  private def access(user: Option[String]): Either[Setting.Problem, Access] =
    Layers
      .of(reference, Layers.UserFile(path = None, text = user), Map.empty)
      .flatMap(layers => AccessConfig.access(layers.resolved))

  private def loopback(access: Access): Either[Access.Problem, Access.Admission] =
    val remote = Access.Written("127.0.0.1").address.getOrElse(fail("no address"))
    access.admit(
      Access.Request(
        remote,
        forwarding = Forwarding.Absent,
        host = Some(Access.Written("localhost:8000")),
        origin = None,
        bearer = None,
        change = Access.Change.Reads,
        session = Access.Session.Absent
      )
    )

  test("the bundled defaults admit the loopback without a key as no one, and nothing else"):
    val found = access(None).fold(problem => fail(problem.toString), identity)
    assertEquals(loopback(found), Right(Access.Admission.Anonymous))
    assertEquals(found.authenticated, Vector.empty)

  test("a network that does not parse is refused, naming its setting"):
    assertEquals(
      access(Some("histmersion.auth.refused-networks = [\"10.0.0.0/40\"]")),
      Left(Setting.Problem.Malformed(Setting.Key("histmersion.auth.refused-networks")))
    )
