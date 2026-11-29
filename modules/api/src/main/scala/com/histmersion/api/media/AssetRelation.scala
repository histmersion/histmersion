package com.histmersion
package api.media
import com.histmersion.api.given
import io.github.iltotore.iron.constraint.any.Pure
object AssetRelation:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]

  val Depicts: Wire = Wire("depicts")
  val TakenAt: Wire = Wire("taken_at")
  val Illustrates: Wire = Wire("illustrates")
  val PageOf: Wire = Wire("page_of")
  val all: List[Wire] = List(Depicts, TakenAt, Illustrates, PageOf)
