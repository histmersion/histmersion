package com.histmersion
package util.database

import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import java.net.InetSocketAddress

import scala.util.Try

object PgTarget:
  type Argument = Argument.T
  object Argument extends Newtype[String, Pure]:
    private[database] def of(text: String): Argument = carry(text)

  final case class Target private[PgTarget] (arguments: Vector[Argument])

  enum Refused extends Problem derives CanEqual:
    case UnsupportedUrl
    def outcome: Outcome = Outcome.Usage

  def from(url: DatabaseSettings.Url): Either[Problems, Target] =
    val text = DatabaseSettings.Url.text(url).trim
    val rest = text.stripPrefix("jdbc:postgresql:").takeWhile(_ != '?')
    val (authority, name) =
      if rest.startsWith("//") then
        val split = rest.drop(2).indexOf('/')
        if split < 0 then (rest.drop(2), "") else (rest.drop(2).take(split), rest.drop(2).drop(split + 1))
      else ("", rest)
    val colon = authority.lastIndexOf(':')
    val hasPort = colon >= 0 && colon > authority.lastIndexOf(']')
    val host = if hasPort then authority.take(colon) else authority
    val port = Option.when(hasPort)(authority.drop(colon + 1))
    if !text.startsWith("jdbc:postgresql:") || name.isBlank || name.contains('/') ||
      authority.contains('@') || authority.contains(',') || port.exists(p =>
        !p.toIntOption.exists(number => number > 0 && Try(InetSocketAddress.createUnresolved(host, number)).isSuccess)
      )
    then Left(NonEmptyVector.one(Refused.UnsupportedUrl))
    else
      val hosts =
        Option.when(host.nonEmpty)(host.stripPrefix("[").stripSuffix("]")).toVector.flatMap(h => Vector("-h", h))
      Right(Target((hosts ++ port.toVector.flatMap(p => Vector("-p", p)) ++ Vector("-d", name, "-w")).map(Argument.of)))
