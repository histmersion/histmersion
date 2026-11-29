package com.histmersion
package api.aliases
import io.github.iltotore.iron.*

type RecordNoun = RecordNoun.T
object RecordNoun extends Newtype[String, Pure]
