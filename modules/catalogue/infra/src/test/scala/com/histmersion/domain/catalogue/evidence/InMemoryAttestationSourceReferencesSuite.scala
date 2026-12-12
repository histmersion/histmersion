package com.histmersion
package domain.catalogue.evidence

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems

import java.util.concurrent.atomic.AtomicReference

final class InMemoryAttestationSourceReferencesSuite extends AttestationSourceReferencesContract:
  protected def withWorld[A](use: World => A): A =
    val state = AtomicReference(EvidenceSamples.state)
    use(
      World(
        service = AttestationService.InMemory(state),
        references = Attestation.SourceReferences.InMemory(state),
        read = [B] =>
          (work: ReadTx ?=> Either[Problems, B]) =>
            given ReadTx = new WriteTx {}
            work
        ,
        write = [B] =>
          (work: WriteTx ?=> Either[Problems, B]) =>
            given WriteTx = new WriteTx {}
            work
      )
    )
