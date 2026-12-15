package com.histmersion
package domain.media.assets

import domain.kernel.problem.Problems
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

import scala.annotation.tailrec
import scala.caps.SharedCapability

final case class NewFigure(
    name: Name,
    mime: Mime,
    bytes: Bytes,
    width: Option[NewFigure.Width],
    height: Option[NewFigure.Height]
) derives CanEqual:
  def sha256: Bytes.Digest = Bytes.sha256(bytes)

object NewFigure:
  type Width = Width.T
  object Width extends Newtype[Int, Pure]:
    private[media] def of(pixels: Int): Width = carry(pixels)

  type Height = Height.T
  object Height extends Newtype[Int, Pure]:
    private[media] def of(pixels: Int): Height = carry(pixels)

  final case class File(name: Name, bytes: Bytes, width: Option[Width], height: Option[Height])

  object File:
    def prepare(file: File, mime: Mime, limit: Bytes.Limit): Option[NewFigure] =
      Option.when(Bytes.admitted(file.bytes, limit))(
        file
          .into[NewFigure]
          .withFieldComputed(_.name, file => Name.sanitized(file.name))
          .withFieldConst(_.mime, mime)
          .transform
      )

  trait Measure:
    def file(name: Name, bytes: Bytes): File

  trait Thumbnails extends SharedCapability:
    def thumbnail(figure: NewFigure): Either[Problems, NewFigure]

  def select(files: Vector[File], limit: Bytes.Limit): Vector[NewFigure] =
    val byName = files.groupBy(_.name)
    Name.ordered(files.map(_.name).distinct).flatMap(name => byName.getOrElse(name, Vector.empty)).flatMap { file =>
      val mime = Mime.ofName(file.name)
      Option.when(Mime.image(mime))(file).flatMap(File.prepare(_, mime, limit))
    }

  def dedupe(figures: Vector[NewFigure]): Vector[NewFigure] =
    @tailrec def loop(
        rest: List[NewFigure],
        names: Set[Name],
        hashes: Set[Bytes.Digest],
        kept: Vector[NewFigure]
    ): Vector[NewFigure] =
      rest match
        case Nil            => kept
        case figure :: tail =>
          val hash = figure.sha256
          if names(figure.name) || hashes(hash) then loop(tail, names, hashes, kept)
          else loop(tail, names + figure.name, hashes + hash, kept :+ figure)
    loop(figures.toList, Set.empty, Set.empty, Vector.empty)
