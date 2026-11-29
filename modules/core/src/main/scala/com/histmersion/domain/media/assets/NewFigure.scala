package com.histmersion
package domain.media.assets
import com.histmersion.util.problem.{External, Problem}
import com.histmersion.util.problem.Problem.{Count, Invalid, Raw}

import com.histmersion.api.media.{AssetInput, AssetLinks, ImageSize}

import scala.annotation.tailrec
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
final case class NewFigure(
    name: NewFigure.Name,
    mime: NewFigure.Mime,
    bytes: NewFigure.Bytes,
    width: Option[NewFigure.Width],
    height: Option[NewFigure.Height]
):

  def sha256: Sha256 = NewFigure.sha256(bytes)

object NewFigure:

  type Bytes = Bytes.T
  object Bytes extends Newtype[Array[Byte], Pure]

  type Name = Name.T
  object Name extends Newtype[String, Pure]
  type Mime = Mime.T
  object Mime extends Newtype[String, Pure]
  type Width = Width.T
  object Width extends Newtype[Int, Pure]
  type Height = Height.T
  object Height extends Newtype[Int, Pure]

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G44PlainDef, "pending G1 (the parameter takes the newtype, not its raw value)")
  def of(in: AssetInput, maxBytes: ByteCount): Either[Problem, NewFigure] =
    val name = AssetLinks.safeName(in.name.value)
    scala.util
      .Try(java.util.Base64.getDecoder.decode(in.base64.value.trim))
      .toEither
      .left
      .map(e => Invalid.Broken.here(Invalid.Rule.AssetBase64(Raw.of(name), External.Reported.of(s"${e.getMessage}"))))
      .flatMap { raw =>
        if raw.isEmpty then Left(Invalid.Broken.here(Invalid.Rule.AssetEmpty(Raw.of(name))))
        else if raw.length > maxBytes.value then
          Left(
            Invalid.Broken.here(Invalid.Rule.AssetBytes(Raw.of(name), Count(raw.length.toLong), Count.of(maxBytes)))
          )
        else
          val size = ImageSize.of(ImageSize.Bytes(raw))
          Right(
            NewFigure(
              Name(name.value),
              Mime(in.mime.value),
              Bytes(raw),
              in.width.orElse(size.map(_._1)).map(w => Width(w.value)),
              in.height.orElse(size.map(_._2)).map(h => Height(h.value))
            )
          )
      }

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def sha256(bytes: Bytes): Sha256 =
    Sha256.assume(
      java.security.MessageDigest
        .getInstance("SHA-256")
        .digest(bytes.value)
        .map(b => f"${b & 0xff}%02x")
        .mkString
    )

  def dedupe(figures: List[NewFigure]): List[NewFigure] =
    @tailrec def loop(
        rest: List[NewFigure],
        shas: Set[Sha256],
        names: Set[Name],
        acc: List[NewFigure]
    ): List[NewFigure] =
      rest match
        case Nil       => acc.reverse
        case a :: tail =>
          val sha = a.sha256
          if shas.contains(sha) || names.contains(a.name) then loop(tail, shas, names, acc)
          else loop(tail, shas + sha, names + a.name, a :: acc)
    loop(figures, Set.empty, Set.empty, Nil)
