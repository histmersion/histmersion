package com.histmersion
package util.data.checks

import com.histmersion.util.data.checks.GuardedWrite.{ConcurrencyToken, FileText, RecordRef}
import com.histmersion.util.database.WritePermit
import io.github.iltotore.iron.constraint.any.Pure

final class GuardedWrite(write: (RecordRef, FileText, Option[ConcurrencyToken]) => WritePermit ?=> Boolean):
  def apply(record: RecordRef, text: FileText, token: Option[ConcurrencyToken])(using WritePermit): Boolean =
    write(record, text, token)

object GuardedWrite:
  type ConcurrencyToken = ConcurrencyToken.T
  object ConcurrencyToken extends Newtype[String, Pure]
  type FileText = FileText.T
  object FileText extends Newtype[String, Pure]
  type RecordRef = RecordRef.T
  object RecordRef extends Newtype[String, Pure]
