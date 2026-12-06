package com.histmersion.plugin.testkit

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromArray, writeToArray, JsonReaderException}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.Newtype
import com.histmersion.plugin.testkit.recorded.Exchange
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.storage.{Content, Files, Key, Location, Root}
import io.github.iltotore.iron.constraint.any.Pure
import scala.annotation.tailrec

final private[testkit] class Recordings(files: Files, directory: Root):
  def written(number: Recordings.Number, exchange: Exchange, body: Content): Either[Problems, Unit] =
    for
      described <- key(Recordings.Name.described(number))
      kept <- key(Recordings.Name.body(number))
      _ <- files.write(described, Content.of(IArray.unsafeFromArray(writeToArray(exchange))))
      _ <- files.write(kept, body)
    yield ()

  def cleared: Either[Problems, Unit] =
    @tailrec def from(number: Recordings.Number): Either[Problems, Unit] =
      held(number) match
        case Left(problems)       => Left(problems)
        case Right(None)          => Right(())
        case Right(Some(entries)) =>
          entries.map(files.delete).collectFirst { case Left(problems) => problems } match
            case Some(problems) => Left(problems)
            case None           => from(Recordings.Number.after(number))
    from(Recordings.Number.first)

  def all: Either[Problems, Vector[Recordings.Entry]] =
    @tailrec def from(
        number: Recordings.Number,
        read: Vector[Recordings.Entry]
    ): Either[Problems, Vector[Recordings.Entry]] =
      held(number) match
        case Left(problems)                       => Left(problems)
        case Right(None)                          => Right(read)
        case Right(Some(Vector(described, kept))) =>
          entry(described = described, kept = kept) match
            case Left(problems) => Left(problems)
            case Right(found)   => from(Recordings.Number.after(number), read :+ found)
        case Right(Some(_)) => Left(NonEmptyVector.one(TestkitProblem.Unreadable(directory)))
    from(Recordings.Number.first, Vector.empty)

  private def held(number: Recordings.Number): Either[Problems, Option[Vector[Key]]] =
    for
      described <- key(Recordings.Name.described(number))
      kept <- key(Recordings.Name.body(number))
    yield Option.when(files.exists(described))(Vector(described, kept))

  private def entry(described: Key, kept: Key): Either[Problems, Recordings.Entry] =
    for
      text <- files.read(described)
      exchange <- parsed(text)
      body <- if files.exists(kept) then files.read(kept) else Right(Content.of(IArray.empty[Byte]))
    yield Recordings.Entry(exchange, body)

  private def key(name: Recordings.Name): Either[Problems, Key] =
    Key.lift.parsed(name).left.map(_ => NonEmptyVector.one(TestkitProblem.Unreadable(directory)))

  private def parsed(text: Content): Either[Problems, Exchange] =
    try Right(readFromArray[Exchange](Array.from(text.toBytes)))
    catch case _: JsonReaderException => Left(NonEmptyVector.one(TestkitProblem.Unreadable(directory)))

object Recordings:
  def mounted(directory: Root): Either[Problems, Recordings] =
    Files.mount(Location.Recordings, directory).map(Recordings(_, directory))

  def existing(directory: Root): Either[Problems, Recordings] =
    Files.existing(Location.Recordings, directory).map(Recordings(_, directory))

  def held(directory: Root): Boolean =
    existing(directory).flatMap(_.held(Number.first)).exists(_.isDefined)

  final case class Entry(exchange: Exchange, body: Content)

  type Number = Number.T
  object Number extends Newtype[Int, Pure]:
    def first: Number = carry(1)
    def after(number: Number): Number = carry(unwrap(number) + 1)
    extension (number: Number) private[Recordings] def padded: String = f"${unwrap(number)}%03d"

  type Name = Name.T
  object Name extends Newtype[String, Pure]:
    private[Recordings] def described(number: Number): Name = carry(s"${number.padded}.json")
    private[Recordings] def body(number: Number): Name = carry(s"${number.padded}.body")
