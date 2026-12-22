package com.histmersion
package util.database.stored

import domain.kernel.entity.Id
import domain.kernel.principal.{Principal, SystemRole, User}
import kernel.boundary.json.NewtypeJson.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec

enum StoredPrincipal derives KindlingsJsonValueCodec:
  case Local, Anonymous
  case Person(user: Id[User])
  case System(role: SystemRole.Wire)

  def principal: Option[Principal] = this match
    case Local        => Some(Principal.Local)
    case Anonymous    => Some(Principal.Anonymous)
    case Person(user) => Some(Principal.Person(user))
    case System(role) => SystemRole.read(role).map(Principal.System(_))

object StoredPrincipal:
  def of(principal: Principal): StoredPrincipal = principal match
    case Principal.Local        => Local
    case Principal.Anonymous    => Anonymous
    case Principal.Person(user) => Person(user)
    case Principal.System(role) => System(role.wire)
