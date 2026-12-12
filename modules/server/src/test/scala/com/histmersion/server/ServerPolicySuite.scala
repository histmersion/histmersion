package com.histmersion
package server

import config.settings.{Layers, ReferenceConf, RolesConfig}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import operations.grant.{Authorizer, Grant}

import munit.FunSuite

final class ServerPolicySuite extends FunSuite:
  private def authorizer: Authorizer =
    val stream = getClass.getClassLoader.getResourceAsStream("reference.conf")
    val reference =
      try String(stream.readAllBytes(), "UTF-8")
      finally stream.close()
    val layers = Layers
      .of(reference, Layers.UserFile.none, Map.empty)
      .fold(problems => fail(problems.toString), identity)
    val roles = RolesConfig
      .roles(layers, ReferenceConf.of(reference).catalogue, ServerPolicy.known)
      .fold(problems => fail(problems.toString), identity)
    Authorizer(ServerPolicy(roles))

  private def read(using grant: Granted.ResearchRead): Principal = grant.principal

  private def write(using grant: Granted.ResearchWrite): Principal = grant.principal

  test("the bundled anonymous role lends research reads and refuses research writes"):
    val policy = authorizer
    assertEquals(policy.permitted(Principal.Anonymous), Vector(Grant.InstanceRead, Grant.ResearchRead))
    assertEquals(policy.lend(Grant.ResearchRead, Principal.Anonymous)(read), Right(Principal.Anonymous))
    assertEquals(
      policy.lend(Grant.ResearchWrite, Principal.Anonymous)(write).left.map(_.toVector),
      Left(Vector(Grant.Problem.NotPermitted(Principal.Anonymous, Grant.ResearchWrite.name)))
    )
