package com.histmersion
package domain.catalogue.evidence

import api.catalogue.evidence.EvidenceOperations
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import operations.grant.{Authorizer, Grant}
import operations.registry.Handlers

final class EvidenceHandlers(controllers: EvidenceControllers, authorizer: Authorizer)
    extends Handlers[EvidenceOperations]:
  def answer[I, O](operation: EvidenceOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
    operation match
      case EvidenceOperations.Attestations =>
        authorizer.lend(Grant.CatalogueRead, principal)(controllers.list(input)).flatten
      case EvidenceOperations.AttestationShow =>
        authorizer.lend(Grant.CatalogueRead, principal)(controllers.show(input)).flatten
      case EvidenceOperations.PutAttestation =>
        authorizer.lend(Grant.CatalogueWrite, principal)(controllers.put(input)).flatten
      case EvidenceOperations.PatchAttestation =>
        authorizer.lend(Grant.CatalogueWrite, principal)(controllers.patch(input)).flatten
      case EvidenceOperations.DeleteAttestation =>
        authorizer.lend(Grant.CatalogueWrite, principal)(controllers.remove(input)).flatten
      case EvidenceOperations.LinksQuery =>
        authorizer
          .lend(Grant.CatalogueRead, principal) {
            controllers.storedLinksQuery(input) match
              case Right(Some(answer)) => Right(answer)
              case Right(None)         =>
                authorizer.lend(Grant.CatalogueWrite, principal)(controllers.linksQuery(input)).flatten
              case Left(problems) => Left(problems)
          }
          .flatten
      case EvidenceOperations.LinksForEvent =>
        authorizer
          .lend(Grant.CatalogueRead, principal) {
            controllers.storedLinksFor(input) match
              case Right(Some(answer)) => Right(answer)
              case Right(None)         =>
                authorizer.lend(Grant.CatalogueWrite, principal)(controllers.linksFor(input)).flatten
              case Left(problems) => Left(problems)
          }
          .flatten
      case EvidenceOperations.ApplyLinks =>
        authorizer
          .lend(Grant.CatalogueRead, principal)(
            authorizer.lend(Grant.CatalogueWrite, principal)(controllers.applyLinks(input)).flatten
          )
          .flatten
