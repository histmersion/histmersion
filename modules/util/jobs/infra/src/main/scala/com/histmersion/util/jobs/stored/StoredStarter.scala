package com.histmersion
package util.jobs.stored

import domain.kernel.entity.Id
import domain.kernel.principal.{Principal, User}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure

final private[jobs] case class StoredStarter(principal: StoredStarter.Identity) derives KindlingsJsonValueCodec

private[jobs] object StoredStarter:
  enum Identity derives KindlingsJsonValueCodec:
    case Local, Anonymous
    case Person(user: Id[User])

    def principal: Principal = this match
      case Local        => Principal.Local
      case Anonymous    => Principal.Anonymous
      case Person(user) => Principal.Person(user)

  object Identity:
    def of(principal: Principal): Identity = principal match
      case Principal.Local        => Identity.Local
      case Principal.Anonymous    => Identity.Anonymous
      case Principal.Person(user) => Identity.Person(user)

  type Document = Document.T
  object Document extends Newtype[String, Pure]:
    def of(principal: Principal): Document = carry(writeToString(StoredStarter(Identity.of(principal))))

    def read(document: Document): Option[Principal] =
      try
        Option(readFromString[StoredStarter](unwrap(document)))
          .flatMap(stored => Option(stored.principal))
          .map(_.principal)
      catch case _: JsonReaderException => None
