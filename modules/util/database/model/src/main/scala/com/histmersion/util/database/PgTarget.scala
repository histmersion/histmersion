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
    private[database] def text(argument: Argument): String = unwrap(argument)

  final class Target private[PgTarget] (connection: Vector[Argument], database: Argument):
    def arguments: Vector[Argument] = connection ++ Vector(Argument.of("-d"), database, Argument.of("-w"))
    def on(name: Replacement.Name): Target =
      Target(connection = connection, database = Argument.of(Replacement.Name.text(name)))

  enum Refused extends Problem derives CanEqual:
    case UnsupportedUrl
    def outcome: Outcome = Outcome.Usage

  private type Split = (Vector[Argument], Argument, Argument, Argument)

  private def split(url: DatabaseSettings.Url): Either[Problems, Split] =
    val text = DatabaseSettings.Url.text(url).trim
    val (address, query) = text.span(_ != '?')
    val rest = address.stripPrefix("jdbc:postgresql:")
    val (authority, name) =
      if rest.startsWith("//") then
        val slash = rest.drop(2).indexOf('/')
        if slash < 0 then (rest.drop(2), "") else (rest.drop(2).take(slash), rest.drop(2).drop(slash + 1))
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
      val connection = (hosts ++ port.toVector.flatMap(p => Vector("-p", p))).map(Argument.of)
      Right((connection, Argument.of(address.dropRight(name.length)), Argument.of(name), Argument.of(query)))

  def from(url: DatabaseSettings.Url): Either[Problems, Target] =
    split(url).map((connection, _, name, _) => Target(connection = connection, database = name))

  private[database] def database(url: DatabaseSettings.Url): Either[Problems, Argument] = split(url).map(_._3)

  def on(url: DatabaseSettings.Url, name: Replacement.Name): Either[Problems, DatabaseSettings.Url] =
    split(url).map((_, prefix, _, query) =>
      DatabaseSettings.Url.written(Argument.text(prefix) + Replacement.Name.text(name) + Argument.text(query))
    )

  def administering(url: DatabaseSettings.Url): Either[Problems, DatabaseSettings.Url] =
    split(url).map((_, prefix, _, query) =>
      DatabaseSettings.Url.written(Argument.text(prefix) + "postgres" + Argument.text(query))
    )
