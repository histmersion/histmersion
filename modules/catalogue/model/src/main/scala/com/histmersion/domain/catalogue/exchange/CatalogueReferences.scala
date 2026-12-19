package com.histmersion
package domain.catalogue.exchange

import domain.catalogue.events.Event
import domain.catalogue.evidence.Attestation
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.identity.Record

trait CatalogueReferences:
  def source(citekey: Event.Citekey): Either[Problems, Option[Id[Record]]]
  def sourceUids(citekeys: Set[Event.Citekey]): Either[Problems, Map[Event.Citekey, Id[Record]]] =
    citekeys.toVector.foldLeft[Either[Problems, Map[Event.Citekey, Id[Record]]]](Right(Map.empty))((done, key) =>
      done.flatMap(found => source(key).map(_.fold(found)(uid => found + (key -> uid))))
    )
  def finding(citekey: Event.Citekey, id: Attestation.TargetId): Either[Problems, Option[Id[Record]]]
