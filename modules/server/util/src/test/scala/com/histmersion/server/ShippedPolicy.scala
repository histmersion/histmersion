package com.histmersion
package server

import config.settings.{Layers, ReferenceConf, RolesConfig, SystemRolesConfig}
import operations.grant.Authorizer

object ShippedPolicy:
  def authorizer: Authorizer =
    val stream = getClass.getClassLoader.getResourceAsStream("reference.conf")
    val reference =
      try String(stream.readAllBytes(), "UTF-8")
      finally stream.close()
    val layers = Layers
      .of(reference, Layers.UserFile.none, Map.empty)
      .fold(problems => throw AssertionError(problems.toString), identity)
    val roles = RolesConfig
      .roles(layers, ReferenceConf.of(reference).catalogue, ServerPolicy.known)
      .fold(problems => throw AssertionError(problems.toString), identity)
    val system = SystemRolesConfig
      .roles(layers.resolved, ServerPolicy.known)
      .fold(problems => throw AssertionError(problems.toString), identity)
    Authorizer(ServerPolicy(roles, system))
