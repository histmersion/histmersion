package com.histmersion
package util.database

import com.augustnagro.magnum.{sql, Frag}

object Timestamps:

  val IsoFormat: Frag = sql"""'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'"""

  val IsoSecondsFormat: Frag = sql"""'YYYY-MM-DD"T"HH24:MI:SS"Z"'"""

  def iso(col: Frag): Frag = sql"to_char($col AT TIME ZONE 'UTC', $IsoFormat)"

  def isoSeconds(col: Frag): Frag = sql"to_char($col AT TIME ZONE 'UTC', $IsoSecondsFormat)"
