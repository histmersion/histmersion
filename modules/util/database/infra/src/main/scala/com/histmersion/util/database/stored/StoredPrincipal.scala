package com.histmersion
package util.database.stored

import domain.kernel.entity.Id
import domain.kernel.principal.{Principal, User}
import kernel.boundary.json.NewtypeJson.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec

enum StoredPrincipal derives KindlingsJsonValueCodec:
  case Local, Anonymous
  case Person(user: Id[User])

  def principal: Principal = this match
    case Local        => Principal.Local
    case Anonymous    => Principal.Anonymous
    case Person(user) => Principal.Person(user)

object StoredPrincipal:
  def of(principal: Principal): StoredPrincipal = principal match
    case Principal.Local        => Local
    case Principal.Anonymous    => Anonymous
    case Principal.Person(user) => Person(user)
