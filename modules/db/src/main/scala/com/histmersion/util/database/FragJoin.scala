package com.histmersion
package util.database

import com.augustnagro.magnum.{sql, Frag}

extension (parts: Seq[Frag])
  def joined(sep: Frag): Frag =
    parts.reduceLeftOption((a, b) => sql"$a$sep$b").getOrElse(sql"")
