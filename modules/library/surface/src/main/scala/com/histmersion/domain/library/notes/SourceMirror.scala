package com.histmersion
package domain.library.notes

import api.library.Citekey as WireCitekey
import domain.kernel.problem.Problems
import domain.library.LibraryControllers
import domain.library.data.LibraryProtocol
import domain.library.sources.SourceService
import util.data.mirror.{Export, Mirror}

final class SourceMirror(sources: SourceService, controllers: LibraryControllers) extends Mirror.Notes:
  def name: Export.Name = LibraryProtocol.notes.name

  def listed: Either[Problems, Vector[Export.Listed]] =
    sources.citekeys.map(_.map(citekey => Export.Listed(Export.Record.lift.carried(citekey), None)))

  def retired: Either[Problems, Vector[Export.Record]] =
    sources.aliases.map(_.map(alias => Export.Record.lift.carried(alias.former)))

  def note(record: Export.Record): Either[Problems, Mirror.Text] =
    controllers.exported(WireCitekey.lift.carried(record)).map(Mirror.Text.lift.carried(_))
