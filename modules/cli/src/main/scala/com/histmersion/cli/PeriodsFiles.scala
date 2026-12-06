package com.histmersion.cli

import com.histmersion.kernel.Newtype
import com.histmersion.util.storage.{Files, Key, Location, Root}
import io.github.iltotore.iron.constraint.any.Pure

object PeriodsFiles:
  def arguments(rest: Vector[String]): Either[String, Vector[String]] =
    rest.toList match
      case "periods" :: "import" :: tail => imported(tail)
      case "periods" :: "seed" :: tail   => seeded(tail)
      case _                             => Right(rest)

  private def imported(rest: List[String]): Either[String, Vector[String]] =
    val (positional, options) = split(rest, Vector.empty, Vector.empty)
    positional match
      case Vector(file) =>
        read(file).map(content =>
          Vector("periods", "import", "--body", content) ++ options.flatMap((name, value) => Vector(s"--$name", value))
        )
      case Vector() => Left("the command needs its file: histmersion periods import <file.json>")
      case many     => Left(s"the command takes one file, not ${many.size.toString}")

  private def seeded(rest: List[String]): Either[String, Vector[String]] =
    val (_, options) = split(rest, Vector.empty, Vector.empty)
    options.collectFirst { case ("file", value) => value } match
      case Some(_) if options.exists(_._1 == "replace") =>
        Left("--replace applies to the bundled seed, not to --file")
      case Some(path) =>
        read(path).map { content =>
          val kept = options.filterNot((name, _) => name == "file" || name == "replace")
          Vector("periods", "import", "--dataset", "seed", "--body", content) ++
            kept.flatMap((name, value) => Vector(s"--$name", value))
        }
      case None => Right(("periods" :: "seed" :: rest).toVector)

  private def split(
      rest: List[String],
      positional: Vector[String],
      options: Vector[(String, String)]
  ): (Vector[String], Vector[(String, String)]) =
    rest match
      case Nil                                     => (positional, options)
      case token :: tail if token.startsWith("--") =>
        token.drop(2).span(_ != '=') match
          case (name, value) if value.nonEmpty => split(tail, positional, options :+ (name -> value.drop(1)))
          case (name, _)                       =>
            tail match
              case value :: more => split(more, positional, options :+ (name -> value))
              case Nil           => split(Nil, positional, options :+ (name -> ""))
      case token :: tail => split(tail, positional :+ token, options)

  private def read(path: String): Either[String, String] =
    val trimmed = path.trim
    val cut = trimmed.lastIndexOf('/')
    val parent = if cut < 0 then "." else if cut == 0 then "/" else trimmed.substring(0, cut)
    val name = trimmed.substring(cut + 1)
    for
      key <- Key.lift.parsed(Raw.of(name)).left.map(_ => s"no such file: $path")
      root <- Root.lift.parsed(Raw.of(parent)).left.map(_ => s"no such file: $path")
      files <- Files.mount(Location.Scratch, root).left.map(_ => s"no such file: $path")
      content <- files.read(key).left.map(_ => s"no such file: $path")
    yield content.text

  private type Raw = Raw.T
  private object Raw extends Newtype[String, Pure]:
    def of(raw: String): Raw = carry(raw)
