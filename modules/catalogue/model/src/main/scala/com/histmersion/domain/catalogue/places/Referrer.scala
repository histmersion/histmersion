package com.histmersion.domain.catalogue.places

import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

trait Referrer:
  def label: Referrer.Label
  def references(id: Place.Id)(using ReadTx): Either[Problems, Int]
  def renamed(from: Place.Id, to: Place.Id)(using WriteTx): Either[Problems, Int]
  def merged(from: Place.Id, into: Place.Id)(using WriteTx): Either[Problems, Int]

object Referrer:
  type Label = Label.T
  object Label extends Newtype[String, Pure]:
    private[places] def lifted(raw: String): Label = carry(raw)
    private[places] def rawOf(value: Label.T): String = unwrap(value)
