package com.histmersion
package domain.personal.stored

import domain.kernel.entity.Id
import domain.kernel.principal.User
import domain.personal.Personal
import kernel.boundary.db.NewtypeDb.given

import com.augustnagro.magnum.{sql, Frag}

final case class StoredOwner(text: String, user: Option[Id[User]]):
  def owner: Either[Malformed, Personal.Owner] = (text, user) match
    case (StoredOwner.local, _) => Right(Personal.Owner.Local)
    case (_, Some(person))      => Right(Personal.Owner.Person(person))
    case (_, None)              => Left(Malformed.UnknownOwner)

object StoredOwner:
  private val local = "local"

  def of(owner: Personal.Owner): StoredOwner = owner match
    case Personal.Owner.Local        => StoredOwner(local, None)
    case Personal.Owner.Person(user) => StoredOwner(user.toString, Some(user))

  def columns: Frag =
    sql"""user_id,
          CASE WHEN user_id ~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$$' THEN user_id::uuid END"""

  def value(owner: Personal.Owner): Frag = owner match
    case Personal.Owner.Local        => sql"$local"
    case Personal.Owner.Person(user) => sql"$user::text"

  def is(owner: Personal.Owner): Frag = sql"user_id = ${value(owner)}"
