package com.histmersion
package server

import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.ingest.Ingest
import operations.grant.{Authorizer, Grant}

final class IngestAuthority(authorizer: Authorizer) extends Ingest.Authority:
  def writing[C^, A](principal: Principal)(
      work: (Granted.LibraryWrite ?-> Either[Problems, A])^{C}
  ): Either[Problems, A] =
    authorizer.lend(Grant.LibraryWrite, principal)(work).flatten
