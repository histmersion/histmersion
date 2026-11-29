package com.histmersion
package util.data.backup

import com.histmersion.util.data.TableName
import io.github.iltotore.iron.constraint.any.Pure

final case class GuardedTable(table: TableName, noun: GuardedTable.Noun)

object GuardedTable:
  type Noun = Noun.T
  object Noun extends Newtype[String, Pure]
