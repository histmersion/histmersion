package com.histmersion
package util.plugins

import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector
import util.plugins.stored.RelinkRow
import util.storage.{Files, Key}

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString

import scala.util.Try

final class StoredRelinkRecord(bin: Files^) extends RelinkRecord:
  def linked(): Either[Problems, Option[LinkedPlugins]] =
    if !bin.exists(StoredRelinkRecord.record) then Right(None)
    else
      bin.read(StoredRelinkRecord.record).flatMap { content =>
        Try(readFromString[RelinkRow](content.text)).toEither.left
          .map(_ => NonEmptyVector.one(RelinkRecord.Problem.Unreadable))
          .map(row => Some(LinkedPlugins.of(row.model)))
      }

object StoredRelinkRecord:
  def record: Key = Key("histmersion-server.plugin-set.json")
