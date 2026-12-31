package com.histmersion
package server

import domain.automation.managers.{Manager, Supervisor}
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.sources.SourceService

final class HeldSources(sources: SourceService) extends Supervisor.Sources:
  def present(held: Set[Manager.Item.Hold.Source]): Either[Problems, Set[Manager.Item.Hold.Source]] =
    held.toVector
      .foldLeft[Either[Problems, Set[Manager.Item.Hold.Source]]](Right(Set.empty))((done, source) =>
        done.flatMap(found =>
          Citekey.lift.parsed(source).toOption match
            case None          => Right(found)
            case Some(citekey) =>
              sources.current(citekey).map(current => if current.isEmpty then found else found + source)
        )
      )
