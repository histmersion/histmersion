package com.histmersion
package util.database

import com.augustnagro.magnum.{sql, Frag}

object Condition:
  def allOf(parts: Vector[Frag]): Frag = joined(parts = parts, connective = sql"AND", identity = sql"TRUE")

  def anyOf(parts: Vector[Frag]): Frag = joined(parts = parts, connective = sql"OR", identity = sql"FALSE")

  private def joined(parts: Vector[Frag], connective: Frag, identity: Frag): Frag =
    parts.map(part => sql"($part)").reduceLeftOption((one, other) => sql"$one $connective $other") match
      case None                            => identity
      case Some(single) if parts.size == 1 => single
      case Some(several)                   => sql"($several)"
