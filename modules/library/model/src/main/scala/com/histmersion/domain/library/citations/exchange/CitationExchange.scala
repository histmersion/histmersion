package com.histmersion
package domain.library.citations.exchange

import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import domain.library.{Citekey, LibraryState}
import domain.library.citations.Edge

import java.util.concurrent.atomic.AtomicReference

trait CitationExchange:
  def wired(citekey: Citekey)(using ReadTx): Either[Problems, Edge.Wired]

object CitationExchange:
  trait Repository:
    def wired(citekey: Citekey)(using ReadTx): Either[Problems, Edge.Wired]

  def apply(repository: Repository): CitationExchange = Implementation(repository)

  final private class Implementation(repository: Repository) extends CitationExchange:
    def wired(citekey: Citekey)(using ReadTx): Either[Problems, Edge.Wired] = repository.wired(citekey)

  final class InMemory(state: AtomicReference[LibraryState]) extends CitationExchange:
    def wired(citekey: Citekey)(using ReadTx): Either[Problems, Edge.Wired] =
      val current = state.get()
      Right(Edge.Wired(current.edges.filter(_.from == citekey), current.unresolved.filter(_.from == citekey)))
