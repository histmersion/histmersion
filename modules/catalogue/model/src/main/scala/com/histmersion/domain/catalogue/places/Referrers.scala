package com.histmersion.domain.catalogue.places

import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}
import com.histmersion.domain.kernel.problem.Problems

final case class Referrers(all: Vector[Referrer]):
  def references(id: Place.Id)(using ReadTx): Either[Problems, Vector[(Referrer.Label, Place.Problem.Reference)]] =
    all.foldLeft[Either[Problems, Vector[(Referrer.Label, Place.Problem.Reference)]]](Right(Vector.empty)) {
      (soFar, referrer) =>
        for
          counted <- soFar
          found <- referrer.references(id)
        yield
          if found > 0 then
            counted :+ (referrer.label -> Place.Problem.Reference(
              Place.Problem.Reference.What.lifted(Referrer.Label.rawOf(referrer.label)),
              Place.Problem.Reference.Count.lifted(found)
            ))
          else counted
    }

  def renamed(from: Place.Id, to: Place.Id)(using WriteTx): Either[Problems, Vector[Referrer.Label]] =
    all.foldLeft[Either[Problems, Vector[Referrer.Label]]](Right(Vector.empty)) { (soFar, referrer) =>
      for
        moved <- soFar
        count <- referrer.renamed(from = from, to = to)
      yield if count > 0 then moved :+ referrer.label else moved
    }

  def merged(from: Place.Id, into: Place.Id)(using WriteTx): Either[Problems, Vector[Referrer.Label]] =
    all.foldLeft[Either[Problems, Vector[Referrer.Label]]](Right(Vector.empty)) { (soFar, referrer) =>
      for
        moved <- soFar
        count <- referrer.merged(from = from, into = into)
      yield if count > 0 then moved :+ referrer.label else moved
    }

object Referrers:
  def none: Referrers = Referrers(Vector.empty)
