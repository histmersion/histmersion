package com.histmersion.cli

import com.histmersion.api.kernel.Markdown
import com.histmersion.api.kernel.operation.{Answer, Catalogue, Command, Rendered}
import com.histmersion.api.library.LibraryOperations
import com.histmersion.api.personal.PersonalOperations
import com.histmersion.api.settings.SettingsOperations
import com.histmersion.api.settings.instance.InstanceOperations
import com.histmersion.cli.kernel.Shell

final class CatalogueRendering private (entries: Vector[CatalogueRendering.Entry]) extends Shell.Rendering:
  def markdown(command: Command, status: Int, body: String): Option[Markdown] =
    entries.find(_.words == command.words).flatMap(_.rendered(status, body))

object CatalogueRendering:
  final private class Entry(val words: Vector[Command.Word], render: (Int, String) -> Option[Markdown]):
    def rendered(status: Int, body: String): Option[Markdown] = render(status, body)

  private def entry[Op[_, _], I, O](catalogue: Catalogue[Op] & Rendered[Op], declared: Op[I, O]): Entry =
    val operation = catalogue.operation(declared)
    Entry(
      catalogue.words(declared),
      (status, body) =>
        Answer.of(operation, status, body) match
          case Answer.Answered(value) => Some(catalogue.markdown(declared, value))
          case Answer.Refused(_)      => None
          case Answer.Garbled         => None
    )

  private def of[Op[_, _]](catalogue: Catalogue[Op] & Rendered[Op]): Vector[Entry] =
    catalogue.operations.map(declared => entry(catalogue, declared.declared))

  def every: CatalogueRendering =
    CatalogueRendering(
      of(InstanceOperations) ++ of(SettingsOperations) ++ of(PersonalOperations) ++ of(LibraryOperations)
    )
