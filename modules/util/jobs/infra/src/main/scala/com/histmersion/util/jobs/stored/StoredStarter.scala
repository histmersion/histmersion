package com.histmersion
package util.jobs.stored

import domain.kernel.entity.Id
import domain.kernel.principal.{Principal, User}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.jobs.RunJobs

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

final private[jobs] case class StoredStarter(
    principal: Option[StoredStarter.Identity],
    continuation: Option[StoredStarter.Continuation]
) derives KindlingsJsonValueCodec

private[jobs] object StoredStarter:
  final case class Decoded(principal: Option[Principal], continuation: Option[RunJobs.Continuation])
  final case class Continuation(
      seq: Option[RunJobs.Continuation.Seq],
      name: Option[RunJobs.Continuation.Name],
      output: Option[RunJobs.Document],
      writes: Option[Vector[Option[RunJobs.Document]]],
      offset: Option[RunJobs.Continuation.Offset]
  ) derives KindlingsJsonValueCodec:
    def decoded: Option[RunJobs.Continuation] =
      for
        sequence <- seq
        step <- name
        state <- output
        tape <- writes
        position <- offset
        retained <- tape.foldLeft[Option[Vector[RunJobs.Document]]](Some(Vector.empty))((before, document) =>
          for kept <- before; value <- document; _ <- Text.json(value) yield kept :+ value
        )
        _ <- Text.json(state)
      yield this
        .into[RunJobs.Continuation]
        .withFieldConst(_.seq, sequence)
        .withFieldConst(_.name, step)
        .withFieldConst(_.output, state)
        .withFieldConst(_.writes, retained)
        .withFieldConst(_.offset, position)
        .transform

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
    def of(principal: Principal): Document = carry(writeToString(StoredStarter(Some(Identity.of(principal)), None)))

    def detail(principal: Option[Principal], continuation: Option[RunJobs.Continuation]): Option[Document] =
      Option.when(principal.nonEmpty || continuation.nonEmpty)(
        carry(
          writeToString(
            StoredStarter(
              principal.map(Identity.of),
              continuation.map(frame =>
                frame
                  .into[Continuation]
                  .withFieldComputed(_.seq, value => Some(value.seq))
                  .withFieldComputed(_.name, value => Some(value.name))
                  .withFieldComputed(_.output, value => Some(value.output))
                  .withFieldComputed(_.writes, value => Some(value.writes.map(Some(_))))
                  .withFieldComputed(_.offset, value => Some(value.offset))
                  .transform
              )
            )
          )
        )
      )

    def read(document: Document): Option[Principal] = decoded(document).flatMap(_.principal)

    def decoded(document: Document): Option[Decoded] =
      try
        for
          stored <- Option(readFromString[StoredStarter](unwrap(document)))
          _ <- Option.when(stored.principal.nonEmpty || stored.continuation.nonEmpty)(())
          continuation <- stored.continuation.fold[Option[Option[RunJobs.Continuation]]](Some(None))(
            _.decoded.map(Some(_))
          )
        yield Decoded(stored.principal.map(_.principal), continuation)
      catch case _: JsonReaderException => None

  private object Text extends Newtype[String, Pure]:
    def json(document: RunJobs.Document): Option[Unit] =
      try
        val _ = readFromString[Json](unwrap(lift.carried(document)))
        Some(())
      catch case _: JsonReaderException => None
