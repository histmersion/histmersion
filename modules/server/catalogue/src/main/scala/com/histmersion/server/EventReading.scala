package com.histmersion
package server

import domain.catalogue.events.Event
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}

final class EventReading(authorizer: Authorizer) extends Event.Referable.Reading:
  def lent[A](work: Granted.CatalogueRead ?-> Either[Problems, A]): Either[Problems, A] =
    authorizer.lend(Grant.CatalogueRead, Principal.Local)(work).flatten
